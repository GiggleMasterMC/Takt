"""Write the common Minecraft 26.3 datapack layout for benchmark scenarios"""

from collections.abc import Iterable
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
