"""Read-only input for one or more local runs"""

from dataclasses import dataclass
from pathlib import Path
import shutil

from .config import LOCAL

IGNORE = shutil.ignore_patterns(
    "*.sparkprofile",
    "*.jfr",
    "session.lock",
    "bench-console.log",
    "taktbench-*.json",
    "taktbench-*.csv",
    "taktbench-complete",
    "first-ticks.csv",
    "first-metrics.json",
    "repeat-ticks.csv",
    "repeat-metrics.json",
)


@dataclass(frozen=True, slots=True)
class Fixture:
    root: Path
    files: tuple[str, ...] = ()

    @classmethod
    def load(cls, name: str) -> "Fixture":
        if not name or Path(name).name != name or name == "..":
            raise ValueError(f"Invalid fixture name: {name}")
        return cls((LOCAL / "fixtures" / name).resolve(strict=True))

    def copy_to(self, directory: Path) -> None:
        source = self.root.resolve(strict=True)
        if directory.resolve().is_relative_to(source):
            raise ValueError("Keep run directories outside the source fixture")
        if not self.files:
            shutil.copytree(source, directory, dirs_exist_ok=True, ignore=IGNORE)
            return
        for name in self.files:
            if Path(name).name != name or name in ("", ".."):
                raise ValueError(f"Invalid fixture entry: {name}")
            entry = source / name
            if entry.is_dir():
                shutil.copytree(entry, directory / name, ignore=IGNORE)
            else:
                shutil.copy2(entry, directory / name)
