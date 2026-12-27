"""Carpet player commands and the corresponding on-disk snapshot"""

from __future__ import annotations

from dataclasses import dataclass
import gzip
import json
from pathlib import Path
import struct
from typing import TYPE_CHECKING, TypedDict, cast

if TYPE_CHECKING:
    from .console import Console


class Profile(TypedDict):
    name: str
    uuid: str


@dataclass(frozen=True)
class Player:
    name: str

    def spawn(self, console: Console) -> None:
        console.query(f"player {self.name} spawn", f"{self.name} joined the game")

    def set_level(self, console: Console, level: int) -> None:
        console.query(
            f"experience set {self.name} {level} levels",
            f"Set {level} experience levels",
        )

    def assert_loaded(self, console: Console, level: int) -> None:
        line = console.query(
            f"experience query {self.name} levels", "experience level"
        ).string
        assert f" {level} " in line, line

    def save_file(self, directory: Path) -> Path:
        profiles = cast(
            list[Profile],
            json.loads((directory / "usercache.json").read_text(encoding="utf-8")),
        )
        player = next(
            profile["uuid"] for profile in profiles if profile["name"] == self.name
        )
        return directory / "world/players/data" / f"{player}.dat"

    def assert_saved(self, directory: Path, level: int) -> None:
        data = gzip.decompress(self.save_file(directory).read_bytes())
        tag = b"\x03\x00\x07XpLevel"
        actual = struct.unpack_from(">i", data, data.index(tag) + len(tag))[0]
        assert actual == level, f"{self.name}: expected XP level {level}, got {actual}"


def player_data(path: Path) -> bytes:
    encoded = path.read_bytes()
    raw = gzip.decompress(encoded)
    assert raw[0] == 10 and b"XpLevel" in raw, path
    return encoded
