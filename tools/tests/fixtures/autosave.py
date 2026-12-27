"""Drive the test probe and read its autosave observations"""

from collections.abc import Generator
from contextlib import contextmanager
from pathlib import Path
import re
from typing import NamedTuple

from tools.server import Console, Server


class PlayerSave(NamedTuple):
    tick: int
    name: str
    level: int


class AutosaveTiming(NamedTuple):
    deadline: float
    deadline_nbt: float
    chunks: float
    other: float
    early: float
    early_nbt: float


@contextmanager
def force_write_failure(directory: Path, *, once: bool = False) -> Generator[Path]:
    marker = directory / ("FAIL_NEXT_PLAYER_FORCE" if once else "FAIL_PLAYER_FORCE")
    marker.touch(exist_ok=False)
    try:
        yield marker
    finally:
        marker.unlink(missing_ok=True)


def read_saves(console: Console, start: int) -> list[PlayerSave]:
    log = console.read_log(start)
    return [
        PlayerSave(int(tick), name, int(xp))
        for tick, name, xp in re.findall(
            r"AUTOSAVE_TEST_PLAYER tick=(\d+) name=(\w+) xp=(\d+)", log
        )
    ]


def read_autosave_timing(console: Console) -> AutosaveTiming:
    line = console.query("takt status", "Last autosave:").string
    match = re.search(
        r"deadline ([\d.]+) ms \(player NBT ([\d.]+) ms, chunk saves ([\d.]+) ms, "
        r"other ([\d.]+) ms\) \| early player saves ([\d.]+) ms \(NBT ([\d.]+) ms\)",
        line,
    )
    assert match, line
    milliseconds = AutosaveTiming(*map(float, match.groups()))
    deadline, nbt, chunks, other, *_ = milliseconds
    assert deadline > 0 and chunks > 0 and other > 0, line
    assert abs(deadline - nbt - chunks - other) <= 0.021, line
    return milliseconds


def run_autosave(server: Server, remaining: int) -> tuple[int, list[PlayerSave]]:
    console = server.console
    start = console.log_position()
    request = server.directory / "ARM_TEST_AUTOSAVE"
    staged = request.with_suffix(".pending")
    try:
        staged.write_text(str(remaining), encoding="ascii")
        staged.replace(request)
        finished = console.wait_for("AUTOSAVE_TEST_END", 30)
    finally:
        staged.unlink(missing_ok=True)
        request.unlink(missing_ok=True)
    return int(finished.rsplit("tick=", 1)[1]), read_saves(console, start)
