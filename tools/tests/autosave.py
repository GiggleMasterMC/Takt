"""Verify save rotation, retries and restart behavior"""

import re
from collections.abc import Generator
from contextlib import contextmanager
from pathlib import Path
from typing import NamedTuple
from uuid import uuid4

from tools.server import Console, Player, Server
from tools.server.player import player_data
from .setup import start_checked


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
def force_write_failure(marker: Path) -> Generator[None]:
    marker.touch(exist_ok=False)
    try:
        yield
    finally:
        marker.unlink(missing_ok=True)


def check_save_rotation(server: Server, test_failure: bool) -> None:
    directory = server.directory
    player = Player("AutosaveCheck")
    failure_marker = directory / "FAIL_PLAYER_FORCE"
    console = start_checked(server, "first-start.log")
    player.spawn(console)
    player.set_level(console, 7)
    console.query("save-all", "Saved the game")
    current = player.save_file(directory)
    backup = current.with_suffix(".dat_old")
    player.assert_saved(directory, 7)
    first = player_data(current)

    player.set_level(console, 11)
    console.query("save-all", "Saved the game")
    player.assert_saved(directory, 11)
    second = player_data(current)
    assert second != first and player_data(backup) == first
    print(
        f"BACKUP_OK player data {len(second)} bytes, previous save preserved",
        flush=True,
    )

    if test_failure:
        with force_write_failure(failure_marker):
            player.set_level(console, 15)
            console.query("save-all", f"Failed to save player data for {player.name}")
            console.wait_for("Saved the game", 30)
            assert player_data(current) == second and player_data(backup) == first
            assert_no_temporary_save(current)
            print(
                "FORCED_IO_FAILURE_OK save and backup unchanged, temporary file removed",
                flush=True,
            )

    player.set_level(console, 17)
    server.stop()
    player.assert_saved(directory, 17)
    assert player_data(current) != second and player_data(backup) == second
    print("SHUTDOWN_SAVE_OK previous save rotated, stop state stored", flush=True)

    console = start_checked(server, "restart.log")
    player.spawn(console)
    player.assert_loaded(console, 17)
    print("RESTART_READ_OK level 17", flush=True)

    server.stop()


def assert_no_temporary_save(current: Path) -> None:
    leftovers = list(current.parent.glob(f"{current.stem}-*.dat"))
    assert not leftovers, f"Temporary player files left after failed write: {leftovers}"


def check_early_retry(
    console: Console, directory: Path, players: list[Player]
) -> AutosaveTiming:
    retrying = players[0]
    current = retrying.save_file(directory)
    previous = player_data(current)
    retrying.set_level(console, 18)
    retry_marker = directory / "FAIL_NEXT_PLAYER_FORCE"
    with force_write_failure(retry_marker):
        deadline, saves = run_autosave(console, directory, 10)
        retry_ticks = [save.tick for save in saves if save.name == retrying.name]
        assert retry_ticks == [deadline - len(players), deadline], saves
        assert not retry_marker.exists()
        retrying.assert_saved(directory, 18)
        assert player_data(current.with_suffix(".dat_old")) == previous
        assert_no_temporary_save(current)
        timing = read_autosave_timing(console)
        assert timing.deadline_nbt > 0 and timing.early_nbt > 0, timing
        print(
            "EARLY_SAVE_RETRY_OK failed early write persisted by the deadline",
            flush=True,
        )
        return timing


def check_staggered(server: Server, expect_staggered: bool) -> None:
    directory = server.directory
    prefix = f"Save{uuid4().hex[:8]}"
    players = [Player(f"{prefix}{letter}") for letter in "ABCDEF"]
    expected_names = sorted(player.name for player in players)
    console = start_checked(server, "staggered-save.log")
    for index, player in enumerate(players):
        player.spawn(console)
        player.set_level(console, index + 7)

    deadline, saves = run_autosave(console, directory, 10)
    assert sorted(save.name for save in saves) == expected_names, saves
    ticks = sorted(save.tick for save in saves)
    expected_ticks = (
        list(range(deadline - len(players), deadline))
        if expect_staggered
        else [deadline] * len(players)
    )
    assert ticks == expected_ticks, (ticks, expected_ticks)
    for index, player in enumerate(players):
        player.assert_saved(directory, index + 7)
    print(
        f"AUTOSAVE_OK {len(players)} players saved on ticks {ticks}, world autosave tick {deadline}",
        flush=True,
    )
    timing: AutosaveTiming | None = None
    if expect_staggered:
        timing = read_autosave_timing(console)
        assert timing.deadline_nbt == 0, timing
        assert timing.early >= timing.early_nbt > 0, timing

    # A shortened countdown leaves no lead time and exercises the deadline fallback
    deadline, saves = run_autosave(console, directory, 1)
    assert sorted(save.name for save in saves) == expected_names, saves
    assert all(save.tick == deadline for save in saves), saves
    print("FALLBACK_OK all players saved at the shortened deadline", flush=True)
    if expect_staggered:
        timing = read_autosave_timing(console)
        assert timing.deadline_nbt > 0, timing
        assert timing.early == timing.early_nbt == 0, timing
        print(
            "AUTOSAVE_PHASES_OK early and deadline work accounted separately",
            flush=True,
        )

        timing = check_early_retry(console, directory, players)

    for index, player in enumerate(players):
        player.set_level(console, index + 20)
    start = console.log_position()
    console.query("save-all flush", "Saved the game")
    saves = read_saves(console, start)
    assert sorted(save.name for save in saves) == expected_names, saves
    assert len({save.tick for save in saves}) == 1, saves
    for index, player in enumerate(players):
        player.assert_saved(directory, index + 20)
    if expect_staggered:
        assert read_autosave_timing(console) == timing
    print("MANUAL_SAVE_OK all players saved together", flush=True)

    leaving = players.pop()
    leaving.set_level(console, 37)
    console.query(f"player {leaving.name} kill", f"{leaving.name} left the game")
    console.wait_for(f"name={leaving.name} xp=37", 30)
    leaving.assert_saved(directory, 37)
    print("LOGOUT_SAVE_OK latest snapshot written on disconnect", flush=True)

    for player in players:
        player.set_level(console, 42)
    server.stop()
    for player in players:
        player.assert_saved(directory, 42)
    print(
        "SHUTDOWN_SAVE_OK latest snapshots written for all online players", flush=True
    )

    console = start_checked(server, "staggered-restart.log")
    for player, level in [(players[0], 42), (leaving, 37)]:
        player.spawn(console)
        player.assert_loaded(console, level)
    print("STAGGERED_RESTART_OK shutdown and logout snapshots both loaded", flush=True)

    server.stop()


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


def run_autosave(
    console: Console, directory: Path, remaining: int
) -> tuple[int, list[PlayerSave]]:
    start = console.log_position()
    request = directory / "ARM_TEST_AUTOSAVE"
    staged = request.with_suffix(".pending")
    try:
        staged.write_text(str(remaining), encoding="ascii")
        staged.replace(request)
        finished = console.wait_for("AUTOSAVE_TEST_END", 30)
    finally:
        staged.unlink(missing_ok=True)
        request.unlink(missing_ok=True)
    return int(finished.rsplit("tick=", 1)[1]), read_saves(console, start)
