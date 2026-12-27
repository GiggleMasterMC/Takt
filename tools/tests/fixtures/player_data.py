"""Read the current and previous Minecraft player saves"""

import gzip
import json
from pathlib import Path
import struct
from typing import TypedDict, cast


class Profile(TypedDict):
    name: str
    uuid: str


def save_file(directory: Path, name: str) -> Path:
    profiles = cast(
        list[Profile],
        json.loads((directory / "usercache.json").read_text(encoding="utf-8")),
    )
    player = next(profile["uuid"] for profile in profiles if profile["name"] == name)
    return directory / "world/players/data" / f"{player}.dat"


def assert_saved(directory: Path, name: str, level: int) -> None:
    data = gzip.decompress(save_file(directory, name).read_bytes())
    tag = b"\x03\x00\x07XpLevel"
    actual = struct.unpack_from(">i", data, data.index(tag) + len(tag))[0]
    assert actual == level, f"{name}: expected XP level {level}, got {actual}"


def player_data(path: Path) -> bytes:
    encoded = path.read_bytes()
    raw = gzip.decompress(encoded)
    assert raw[0] == 10 and b"XpLevel" in raw, path
    return encoded


def assert_no_temporary_save(current: Path) -> None:
    leftovers = list(current.parent.glob(f"{current.stem}-*.dat"))
    assert not leftovers, f"Temporary player files left after failed write: {leftovers}"
