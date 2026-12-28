"""Observe Fabric and Takt after startup, before running a scenario"""

from collections.abc import Collection, Iterable, Mapping
from dataclasses import asdict, dataclass
import re
from types import MappingProxyType

from .environment import ROLE_MODS
from .server import Server
from .variant import ResolvedVariant


def loaded_mods(log: str) -> dict[str, str]:
    """Read the whole Fabric tree, including modules nested inside other JARs"""
    lines = iter(log.splitlines())
    for line in lines:
        if header := re.search(r"Loading (\d+) mods:$", line):
            break
    else:
        raise ValueError("Missing Fabric mod list")

    mods: dict[str, str] = {}
    for line in lines:
        match = re.fullmatch(r"[\s|\\]*-+ ([\w.-]+) (.+)", line)
        if not match:
            break
        key, version = match.groups()
        # Fabric repeats shared nested modules under each parent, but counts them once
        if key in mods and (mods[key] != version or line.lstrip().startswith("- ")):
            raise ValueError(f"Conflicting loaded mod: {key}")
        mods[key] = version
    if len(mods) != int(header[1]):
        raise ValueError(f"Expected {header[1]} loaded mods, found {len(mods)}")
    return mods


@dataclass(frozen=True, slots=True)
class FeatureStatus:
    enabled: bool
    reason: str


_STATE = r"=(on|off) \((.+)\)$"


@dataclass(frozen=True, slots=True)
class Takt:
    server: Server

    def status(self, feature: str) -> FeatureStatus:
        match = self.server.console.query(
            f"takt status {feature}", rf"(?:^| ){re.escape(feature)}{_STATE}"
        )
        return FeatureStatus(match[1] == "on", match[2])

    def check_config(self) -> str:
        header = self.server.console.query(
            "takt config check",
            r"Takt next restart|No pending changes|Cannot read takt\.properties",
        )
        return header[0]

    def features(self, ids: Collection[str]) -> dict[str, FeatureStatus]:
        console = self.server.console
        header = console.query(
            "takt status", r"Takt features \| (\d+) active, (\d+) inactive$"
        )
        active, inactive = int(header[1]), int(header[2])
        if active + inactive != len(ids):
            raise ValueError(f"Feature count differs from the JAR: {header[0]}")

        states: dict[str, FeatureStatus] = {}
        for _ in range(len(ids)):
            match = console.expect(r"(?:^| )([\w.-]+)" + _STATE)
            key = match[1]
            if key not in ids or key in states:
                raise ValueError(f"Unexpected or duplicate status for {key}")
            states[key] = FeatureStatus(match[2] == "on", match[3])
        if sum(state.enabled for state in states.values()) != active:
            raise ValueError(f"Inconsistent active feature count: {header[0]}")
        return states


@dataclass(frozen=True, slots=True)
class RuntimeState:
    mods: Mapping[str, str]
    features: Mapping[str, FeatureStatus]

    @classmethod
    def capture(cls, server: Server, variant: ResolvedVariant) -> "RuntimeState":
        mods = loaded_mods(server.console.read_log())
        features = (
            Takt(server).features(variant.features)
            if variant.build is not None and "takt" in mods
            else {}
        )
        return cls(MappingProxyType(mods), MappingProxyType(features))

    def validate(
        self,
        variant: ResolvedVariant,
        required: Iterable[str],
        excluded: Iterable[str],
        expected: Mapping[str, FeatureStatus] | None = None,
    ) -> None:
        wanted_mods = set(required)
        if variant.build is not None:
            wanted_mods.add("takt")
        elif "takt" in wanted_mods or "takt_test" in wanted_mods:
            raise ValueError(
                f"Cannot require Takt or its test probe for {variant.name}"
            )
        if missing := wanted_mods - self.mods.keys():
            raise ValueError(f"Missing required mods: {sorted(missing)}")
        forbidden = set(excluded) | (ROLE_MODS - wanted_mods)
        if present := forbidden & self.mods.keys():
            raise ValueError(f"Loaded excluded mods: {sorted(present)}")
        if self.features.keys() != variant.features.keys():
            raise ValueError(f"Feature list differs from the JAR for {variant.name}")

        requested = {
            entry.id: FeatureStatus(entry.enabled, "config")
            for entry in variant.overrides
        }
        if expected is not None:
            requested.update(expected)
        for key, wanted in requested.items():
            actual = self.features.get(key)
            if actual != wanted:
                raise ValueError(f"{key}: expected {wanted}, got {actual}")

    def as_dict(self) -> dict[str, object]:
        return {
            "mods": dict(self.mods),
            "features": {key: asdict(value) for key, value in self.features.items()},
        }
