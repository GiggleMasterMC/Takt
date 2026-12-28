"""Freeze the change under test and verify the installed working copy"""

from dataclasses import dataclass, replace
import hashlib
import json
from pathlib import Path
import shutil

from tools.takt import FeatureStatus, RuntimeState
from tools.matrix import ModSet
from tools.variant import ResolvedVariant


def write_json(path: Path, value: object) -> None:
    path.write_text(json.dumps(value, indent=4) + "\n", encoding="utf-8")


def digest(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def world_digest(directory: Path) -> str:
    world = hashlib.sha256()
    for file in sorted(directory.rglob("*")):
        if file.is_file() and file.name != "session.lock":
            world.update(file.relative_to(directory).as_posix().encode())
            world.update(digest(file).encode())
    return world.hexdigest()


@dataclass(frozen=True, slots=True)
class FrozenInputs:
    variants: tuple[ResolvedVariant, ResolvedVariant]
    mods: ModSet
    hashes: dict[str, str]

    @classmethod
    def freeze(
        cls,
        target: Path,
        variants: tuple[ResolvedVariant, ResolvedVariant],
        mods: ModSet,
    ) -> "FrozenInputs":
        builds: dict[Path, Path] = {}
        hashes: dict[str, str] = {}

        def snapshot(source: Path, name: str) -> Path:
            dest = target / name
            expected = digest(source)
            shutil.copy2(source, dest)
            if digest(dest) != expected:
                raise ValueError(f"Corrupt benchmark input: {source}")
            hashes[name] = expected
            return dest

        def freeze_variant(variant: ResolvedVariant) -> ResolvedVariant:
            build = variant.build
            if build is None:
                return variant
            if build not in builds:
                builds[build] = snapshot(build, f"build-{len(builds)}.jar")
            return replace(variant, build=builds[build])

        pair = freeze_variant(variants[0]), freeze_variant(variants[1])
        jars = tuple(
            (
                key,
                snapshot(jar, "takt-benchmark-probe.jar")
                if key == "takt_benchmark_probe"
                else jar,
            )
            for key, jar in mods.jars
        )
        mod_hashes = {key: digest(jar) for key, jar in jars}
        return cls(
            pair,
            replace(mods, jars=jars),
            hashes | {"mod:" + key: value for key, value in mod_hashes.items()},
        )

    def builds(self) -> dict[str, str | None]:
        return {
            v.name: self.hashes[v.build.name] if v.build else None
            for v in self.variants
        }

    def configs(self) -> dict[str, str]:
        return {
            v.name: hashlib.sha256(v.config).hexdigest()
            for v in self.variants
            if v.config is not None
        }

    def install(self, directory: Path, variant: ResolvedVariant) -> None:
        self.mods.install(directory, variant)
        mods = directory / "mods"
        expected = {
            path.name: self.hashes["mod:" + key] for key, path in self.mods.jars
        }
        if variant.build:
            expected["takt.jar"] = self.hashes[variant.build.name]
        if {path.name: digest(path) for path in mods.iterdir()} != expected:
            raise ValueError("Installed JARs differ from frozen inputs")
        config = directory / "config/takt.properties"
        if (config.read_bytes() if config.exists() else None) != variant.config:
            raise ValueError("Installed config differs from the requested variant")


def group_status(variant: ResolvedVariant) -> dict[str, FeatureStatus]:
    groups = variant.groups
    enabled = variant.enabled
    configured = {entry.id for entry in variant.overrides}
    expected: dict[str, FeatureStatus] = {}
    for key, spec in variant.features.items():
        if spec.parent is None and key not in groups:
            continue
        reason = "config" if key in configured else "default"
        if spec.parent is not None and spec.parent not in enabled:
            reason = f"{spec.parent} disabled"
        expected[key] = FeatureStatus(key in enabled, reason)
    return expected


def verify_activation(
    state: RuntimeState,
    variant: ResolvedVariant,
    inputs: FrozenInputs,
    previous: dict[str, RuntimeState],
    feature: str | None,
) -> None:
    state.validate(
        variant,
        inputs.mods.required,
        inputs.mods.environment.mods.exclude,
        group_status(variant),
    )
    if variant.name in previous:
        if state != previous[variant.name]:
            raise ValueError(f"Runtime changed between runs of {variant.name}")
        return
    if previous and feature:
        other = next(iter(previous.values()))
        if other.mods != state.mods:
            raise ValueError("Loaded mods changed during feature comparison")
        changed = {
            key
            for key, value in state.features.items()
            if other.features.get(key) != value
        }
        # Even opt-ins that stay off change reason when their parent switches
        expected = {feature} | {
            key for key, spec in variant.features.items() if spec.parent == feature
        }
        if changed != expected:
            raise ValueError(
                f"Unexpected feature changes: {sorted(changed ^ expected)}"
            )
    previous[variant.name] = state
