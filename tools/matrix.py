"""Resolve the mod set once for every variant in an environment"""

from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path
import shutil
from types import MappingProxyType

from tools.environment import Environment, ModSelection
from tools.server.config import LOCAL
from tools.server.mods import check_jar_names, installed_mods, mod_id
from tools.variant import ResolvedVariant

ROOT = LOCAL.parent
LIBS = ROOT / "build/libs"


def local_path(path: Path) -> Path:
    resolved = path.resolve()
    if not resolved.is_relative_to(ROOT) or resolved == ROOT:
        raise ValueError(f"Keep local files inside {ROOT}: {path}")
    return resolved


def fixture_path(value: str) -> Path:
    path = Path(value)
    if path.name == value and value != "..":
        path = LOCAL / "fixtures" / value
    return local_path(path)


@dataclass(frozen=True, slots=True)
class ModSet:
    environment: Environment
    jars: tuple[tuple[str, Path], ...]

    @property
    def required(self) -> tuple[str, ...]:
        return tuple(key for key, _ in self.jars)

    def install(self, directory: Path, variant: ResolvedVariant) -> None:
        mods = directory / "mods"
        mods.mkdir(exist_ok=True)
        if any(mods.iterdir()):
            raise ValueError("Install into an empty mods directory")
        names = dict(self.jars)
        if variant.build:
            names["takt"] = Path("takt.jar")
        check_jar_names(names)
        for _, jar in self.jars:
            shutil.copy2(jar, mods)
        variant.install(directory)


@dataclass(frozen=True, slots=True)
class Matrix:
    fixture: Path
    inventory: Mapping[str, Path]

    @classmethod
    def load(cls, fixture: Path) -> "Matrix":
        root = local_path(fixture)
        if not (root / "mods").is_dir():
            raise FileNotFoundError(f"No mods directory in fixture {root}")
        return cls(root, MappingProxyType(installed_mods(root / "mods")))

    def resolve(
        self, environment: Environment, *, probe: Path | None, testing: bool = False
    ) -> ModSet:
        selected = environment.mods.resolve(self.inventory)
        if probe:
            expected = "takt_test" if testing else "takt_benchmark_probe"
            if mod_id(probe) != expected:
                raise ValueError(f"Expected {expected} in {probe}")
            selected[expected] = probe
        check_jar_names(selected)
        return ModSet(environment, tuple(sorted(selected.items())))


def environments(mods: ModSelection, matrix: bool) -> tuple[Environment, ...]:
    base = Environment(mods.base, mods)
    if matrix and (mods.include | mods.exclude) & {"lithium", "vmp"}:
        raise ValueError("Select either the matrix or an explicit Lithium/VMP setting")
    return base.matrix() if matrix else (base,)
