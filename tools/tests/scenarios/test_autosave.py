"""Verify save rotation, retries, logout, shutdown and restart on Fabric"""

from uuid import uuid4

import pytest

from tools.server import Player, Server
from tools.tests.fixtures.autosave import (
    AutosaveTiming,
    force_write_failure,
    read_autosave_timing,
    read_saves,
    run_autosave,
)
from tools.tests.fixtures.player_data import (
    assert_no_temporary_save,
    assert_saved,
    player_data,
    save_file,
)
from tools.tests.session import Case, Session

ROTATION = (Case("save", starts=2), Case("forced-failure", starts=2))
PERIODIC = (
    Case("staggered", starts=2),
    Case("vanilla", starts=2, disable=("mixin.autosave",)),
)


@pytest.mark.parametrize("case", ROTATION, ids=[case.name for case in ROTATION])
def test_save_rotation(server: Server, session: Session, case: Case) -> None:
    directory = server.directory
    console = session.start("first-start.log")
    player = server.spawn_player("AutosaveCheck")
    player.set_level(7)
    server.save()
    current = save_file(directory, player.name)
    backup = current.with_suffix(".dat_old")
    assert_saved(directory, player.name, 7)
    first = player_data(current)

    player.set_level(11)
    server.save()
    assert_saved(directory, player.name, 11)
    second = player_data(current)
    assert second != first and player_data(backup) == first
    print(
        f"BACKUP_OK player data {len(second)} bytes, previous save preserved",
        flush=True,
    )

    if case.name == "forced-failure":
        with force_write_failure(directory):
            player.set_level(15)
            console.query("save-all", f"Failed to save player data for {player.name}")
            console.wait_for("Saved the game", 30)
            assert player_data(current) == second and player_data(backup) == first
            assert_no_temporary_save(current)
            print(
                "FORCED_IO_FAILURE_OK save and backup unchanged, temporary file removed",
                flush=True,
            )

    player.set_level(17)
    server.stop()
    assert_saved(directory, player.name, 17)
    assert player_data(current) != second and player_data(backup) == second
    print("SHUTDOWN_SAVE_OK previous save rotated, stop state stored", flush=True)

    session.start("restart.log")
    server.spawn_player(player.name).assert_loaded(17)
    print("RESTART_READ_OK level 17", flush=True)

    server.stop()


def check_early_retry(server: Server, players: list[Player]) -> AutosaveTiming:
    directory = server.directory
    retrying = players[0]
    current = save_file(directory, retrying.name)
    previous = player_data(current)
    retrying.set_level(18)
    with force_write_failure(directory, once=True) as retry_marker:
        deadline, saves = run_autosave(server, 10)
        retry_ticks = [save.tick for save in saves if save.name == retrying.name]
        assert retry_ticks == [deadline - len(players), deadline], saves
        assert not retry_marker.exists()
        assert_saved(directory, retrying.name, 18)
        assert player_data(current.with_suffix(".dat_old")) == previous
        assert_no_temporary_save(current)
        timing = read_autosave_timing(server.console)
        assert timing.deadline_nbt > 0 and timing.early_nbt > 0, timing
        print(
            "EARLY_SAVE_RETRY_OK failed early write persisted by the deadline",
            flush=True,
        )
        return timing


@pytest.mark.parametrize("case", PERIODIC, ids=[case.name for case in PERIODIC])
def test_periodic_save(server: Server, session: Session, case: Case) -> None:
    expect_staggered = case.name == "staggered"
    directory = server.directory
    prefix = f"Save{uuid4().hex[:8]}"
    expected_names = [f"{prefix}{letter}" for letter in "ABCDEF"]
    console = session.start("staggered-save.log")
    players: list[Player] = []
    for index, name in enumerate(expected_names):
        player = server.spawn_player(name)
        players.append(player)
        player.set_level(index + 7)

    deadline, saves = run_autosave(server, 10)
    assert sorted(save.name for save in saves) == expected_names, saves
    ticks = sorted(save.tick for save in saves)
    expected_ticks = (
        list(range(deadline - len(players), deadline))
        if expect_staggered
        else [deadline] * len(players)
    )
    assert ticks == expected_ticks, (ticks, expected_ticks)
    for index, player in enumerate(players):
        assert_saved(directory, player.name, index + 7)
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
    deadline, saves = run_autosave(server, 1)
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

        timing = check_early_retry(server, players)

    for index, player in enumerate(players):
        player.set_level(index + 20)
    start = console.log_position()
    server.save(flush=True)
    saves = read_saves(console, start)
    assert sorted(save.name for save in saves) == expected_names, saves
    assert len({save.tick for save in saves}) == 1, saves
    for index, player in enumerate(players):
        assert_saved(directory, player.name, index + 20)
    if expect_staggered:
        assert read_autosave_timing(console) == timing
    print("MANUAL_SAVE_OK all players saved together", flush=True)

    leaving = players.pop()
    leaving.set_level(37)
    leaving.logout()
    console.wait_for(f"name={leaving.name} xp=37", 30)
    assert_saved(directory, leaving.name, 37)
    print("LOGOUT_SAVE_OK latest snapshot written on disconnect", flush=True)

    for player in players:
        player.set_level(42)
    server.stop()
    for player in players:
        assert_saved(directory, player.name, 42)
    print(
        "SHUTDOWN_SAVE_OK latest snapshots written for all online players", flush=True
    )

    session.start("staggered-restart.log")
    for name, level in [(players[0].name, 42), (leaving.name, 37)]:
        server.spawn_player(name).assert_loaded(level)
    print("STAGGERED_RESTART_OK shutdown and logout snapshots both loaded", flush=True)

    server.stop()
