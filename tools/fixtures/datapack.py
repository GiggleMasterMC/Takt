"""Write the common Minecraft 26.3 datapack layout for benchmark scenarios"""

from collections.abc import Iterable
from dataclasses import dataclass, field
import json
from pathlib import Path


class Datapack:
    def __init__(self, path: Path, namespace: str, description: str):
        path.mkdir(parents=True)
        self.content = path / "data" / namespace
        metadata = {
            "pack": {"description": description, "min_format": 121, "max_format": 121}
        }
        self._write(path / "pack.mcmeta", [json.dumps(metadata)])

    def function(self, name: str, lines: Iterable[str]) -> None:
        self._write(self.content / "function" / f"{name}.mcfunction", lines)

    def predicate(self, name: str, data: object) -> None:
        self._write(self.content / "predicate" / f"{name}.json", [json.dumps(data)])

    @staticmethod
    def _write(path: Path, lines: Iterable[str]) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("\n".join(lines) + "\n", encoding="utf-8")


@dataclass(slots=True)
class StressSetup:
    """Collect commands in execution order, keeping block updates ahead of spawns"""

    pack: Datapack
    terrain: list[str] = field(default_factory=list[str])
    spawn: list[str] = field(default_factory=list[str])
    counters: list[str] = field(default_factory=list[str])

    def write(self) -> None:
        self.pack.function("build", [*self.terrain, "say TAKT_STRESS_BUILT"])
        self.pack.function("spawn", [*self.spawn, "say TAKT_STRESS_SPAWNED"])
        self.pack.function(
            "counts",
            [
                "data modify storage takt_stress:work counts set value {}",
                *self.counters,
            ],
        )


def store_count(key: str, score: str, objective: str) -> str:
    return (
        f"execute store result storage takt_stress:work counts.{key} int 1 "
        f"run scoreboard players get #{score} {objective}"
    )


def count_entities(key: str, selector: str) -> str:
    return f"execute store result storage takt_stress:work counts.{key} int 1 if entity {selector}"
