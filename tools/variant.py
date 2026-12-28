"""Choose one Takt build and its startup configuration"""

from collections.abc import Mapping
from dataclasses import dataclass, replace
import json
from pathlib import Path
import re
import shutil
from types import MappingProxyType
from typing import cast
from zipfile import ZipFile

from .server.config import LOCAL
from .server.mods import mod_id


def validate_name(name: str) -> None:
    if not re.fullmatch(r"[A-Za-z0-9_-]+", name) or name.lower() == "probe":
        raise ValueError(f"Invalid or reserved variant name: {name!r}")


@dataclass(frozen=True, slots=True)
class FeatureSpec:
    enabled_by_default: bool
    parent: str | None


def discover_features(build: Path) -> Mapping[str, FeatureSpec]:
    if mod_id(build) != "takt":
        raise ValueError(f"Expected a Takt JAR: {build}")
    with ZipFile(build) as archive:
        try:
            data: object = json.loads(archive.read("takt-features.json"))
        except KeyError as error:
            raise ValueError(f"Missing takt-features.json in {build}") from error
    if not isinstance(data, list) or not data:
        raise ValueError(f"Invalid takt-features.json in {build}")
    features: dict[str, FeatureSpec] = {}
    for spec in cast(list[object], data):
        if not isinstance(spec, dict):
            raise ValueError(f"Invalid feature in {build}: {spec!r}")
        entry = cast(dict[str, object], spec)
        key = entry.get("id")
        if not isinstance(key, str) or not re.fullmatch(r"[\w.-]+", key):
            raise ValueError(f"Invalid feature ID in {build}: {key!r}")
        if key in features:
            raise ValueError(f"Duplicate feature {key} in {build}")
        default = entry.get("enabledByDefault")
        parent = entry.get("parent")
        if not isinstance(default, bool):
            raise ValueError(f"Invalid default for {key} in {build}")
        if parent is not None and not isinstance(parent, str):
            raise ValueError(f"Invalid parent for {key} in {build}")
        features[key] = FeatureSpec(default, parent)

    for key, feature in features.items():
        if feature.parent is None:
            continue
        owner = features.get(feature.parent)
        if owner is None or owner.parent is not None:
            raise ValueError(f"Invalid parent {feature.parent} for {key} in {build}")
    return MappingProxyType(features)


@dataclass(frozen=True, slots=True)
class FeatureOverride:
    id: str
    enabled: bool


def _read_overrides(config: bytes) -> tuple[FeatureOverride, ...]:
    """Accept plain boolean properties and preserve the original file for Java"""
    overrides: list[FeatureOverride] = []
    for number, line in enumerate(config.decode("utf-8").splitlines(), 1):
        if not line.strip() or line.lstrip().startswith(("#", "!")):
            continue
        match = re.fullmatch(r"\s*([\w.-]+)(?:\s*[=:]\s*|\s+)(true|false)\s*", line)
        if match is None:
            raise ValueError(f"Expected a boolean Takt property on line {number}")
        overrides.append(FeatureOverride(match[1], match[2] == "true"))
    return tuple(overrides)


@dataclass(frozen=True, slots=True)
class Variant:
    name: str
    build: Path | None
    overrides: tuple[FeatureOverride, ...] = ()
    config: Path | None = None

    def __post_init__(self) -> None:
        validate_name(self.name)
        if self.build is None and (self.config is not None or self.overrides):
            raise ValueError("Cannot configure a variant without Takt")
        if self.config is not None and self.overrides:
            raise ValueError("Choose either a complete config or feature overrides")

    @classmethod
    def current(cls, name: str = "current") -> "Variant":
        root = LOCAL.parent
        properties = (root / "gradle.properties").read_text(encoding="utf-8")
        version = re.search(r"^version=(\S+)$", properties, re.MULTILINE)
        if not version:
            raise ValueError("Missing version in gradle.properties")
        return cls(name, root / "build/libs" / f"takt-{version[1]}.jar")

    @classmethod
    def from_jar(cls, path: Path, name: str = "candidate") -> "Variant":
        return cls(name, path)

    @classmethod
    def without_takt(cls, name: str = "control") -> "Variant":
        return cls(name, None)

    def enable(self, *ids: str) -> "Variant":
        return self._with_overrides(ids, True)

    def disable(self, *ids: str) -> "Variant":
        return self._with_overrides(ids, False)

    def _with_overrides(self, ids: tuple[str, ...], enabled: bool) -> "Variant":
        added = tuple(FeatureOverride(key, enabled) for key in ids)
        return replace(self, overrides=self.overrides + added)

    def resolve(self) -> "ResolvedVariant":
        build = self.build.resolve(strict=True) if self.build is not None else None
        features: Mapping[str, FeatureSpec] = (
            discover_features(build) if build is not None else MappingProxyType({})
        )
        config = self.config.read_bytes() if self.config is not None else None
        overrides = _read_overrides(config) if config is not None else self.overrides
        values: dict[str, bool] = {}
        for override in overrides:
            if override.id not in features:
                raise ValueError(f"Unknown feature {override.id} in {build}")
            if override.id in values:
                raise ValueError(f"Duplicate override for {override.id}")
            values[override.id] = override.enabled
        if config is None and values:
            config = "".join(
                f"{key}={str(value).lower()}\n" for key, value in sorted(values.items())
            ).encode("utf-8")
        return ResolvedVariant(self.name, build, config, features, overrides)


@dataclass(frozen=True, slots=True)
class ResolvedVariant:
    name: str
    build: Path | None
    config: bytes | None
    features: Mapping[str, FeatureSpec]
    overrides: tuple[FeatureOverride, ...]

    @property
    def groups(self) -> frozenset[str]:
        return frozenset(
            f.parent for f in self.features.values() if f.parent is not None
        )

    @property
    def enabled(self) -> frozenset[str]:
        """Apply group switches before Fabric checks mods and rule settings"""
        settings = {key: spec.enabled_by_default for key, spec in self.features.items()}
        settings.update((entry.id, entry.enabled) for entry in self.overrides)
        return frozenset(
            key
            for key, spec in self.features.items()
            if settings[key] and (spec.parent is None or settings[spec.parent])
        )

    def install(self, directory: Path) -> None:
        """Install once into the private working copy before the first start"""
        config = directory / "config/takt.properties"
        config.unlink(missing_ok=True)
        if self.build is not None:
            mods = directory / "mods"
            mods.mkdir(exist_ok=True)
            with self.build.open("rb") as source, (mods / "takt.jar").open("xb") as jar:
                shutil.copyfileobj(source, jar)
        if self.config is not None:
            config.parent.mkdir(exist_ok=True)
            config.write_bytes(self.config)
