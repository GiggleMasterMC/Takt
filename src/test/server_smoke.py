"""Run smoke scenarios against fresh copies of a local Fabric server"""

import argparse
import re
from collections.abc import Generator
from contextlib import contextmanager
from enum import Enum
from pathlib import Path
from typing import NamedTuple
from uuid import uuid4

from smoke_login import login
from smoke_player import SmokePlayer, player_data
from smoke_server import DEFAULT_OUTPUT, Console, SmokeFixture, smoke_server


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


def check_save_rotation(directory: Path, test_failure: bool) -> None:
    player = SmokePlayer("AutosaveCheck")
    failure_marker = directory / "FAIL_PLAYER_FORCE"
    with smoke_server(directory, "first-start.log") as server:
        player.spawn(server)
        player.set_level(server, 7)
        server.command("save-all", "Saved the game")
        current = player.save_file(directory)
        backup = current.with_suffix(".dat_old")
        player.assert_saved(directory, 7)
        first = player_data(current)

        player.set_level(server, 11)
        server.command("save-all", "Saved the game")
        player.assert_saved(directory, 11)
        second = player_data(current)
        assert second != first and player_data(backup) == first
        print(
            f"BACKUP_OK player data {len(second)} bytes, previous save preserved",
            flush=True,
        )

        if test_failure:
            with force_write_failure(failure_marker):
                player.set_level(server, 15)
                server.command(
                    "save-all", f"Failed to save player data for {player.name}"
                )
                server.wait_for("Saved the game", 30)
                assert player_data(current) == second and player_data(backup) == first
                assert_no_temporary_save(current)
                print(
                    "FORCED_IO_FAILURE_OK save and backup unchanged, temporary file removed",
                    flush=True,
                )

        player.set_level(server, 17)
    player.assert_saved(directory, 17)
    assert player_data(current) != second and player_data(backup) == second
    print("SHUTDOWN_SAVE_OK previous save rotated, stop state stored", flush=True)

    with smoke_server(directory, "restart.log") as server:
        player.spawn(server)
        player.assert_loaded(server, 17)
        print("RESTART_READ_OK level 17", flush=True)


def assert_no_temporary_save(current: Path) -> None:
    leftovers = list(current.parent.glob(f"{current.stem}-*.dat"))
    assert not leftovers, f"Temporary player files left after failed write: {leftovers}"


def check_early_retry(
    server: Console, directory: Path, players: list[SmokePlayer]
) -> AutosaveTiming:
    retrying = players[0]
    current = retrying.save_file(directory)
    previous = player_data(current)
    retrying.set_level(server, 18)
    retry_marker = directory / "FAIL_NEXT_PLAYER_FORCE"
    with force_write_failure(retry_marker):
        deadline, saves = run_autosave(server, directory, 10)
        retry_ticks = [save.tick for save in saves if save.name == retrying.name]
        assert retry_ticks == [deadline - len(players), deadline], saves
        assert not retry_marker.exists()
        retrying.assert_saved(directory, 18)
        assert player_data(current.with_suffix(".dat_old")) == previous
        assert_no_temporary_save(current)
        timing = read_autosave_timing(server)
        assert timing.deadline_nbt > 0 and timing.early_nbt > 0, timing
        print(
            "EARLY_SAVE_RETRY_OK failed early write persisted by the deadline",
            flush=True,
        )
        return timing


def check_staggered(directory: Path, expect_staggered: bool) -> None:
    prefix = f"Save{uuid4().hex[:8]}"
    players = [SmokePlayer(f"{prefix}{letter}") for letter in "ABCDEF"]
    expected_names = sorted(player.name for player in players)
    with smoke_server(directory, "staggered-save.log") as server:
        for index, player in enumerate(players):
            player.spawn(server)
            player.set_level(server, index + 7)

        deadline, saves = run_autosave(server, directory, 10)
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
            timing = read_autosave_timing(server)
            assert timing.deadline_nbt == 0, timing
            assert timing.early >= timing.early_nbt > 0, timing

        # A shortened countdown leaves no lead time and exercises the deadline fallback
        deadline, saves = run_autosave(server, directory, 1)
        assert sorted(save.name for save in saves) == expected_names, saves
        assert all(save.tick == deadline for save in saves), saves
        print("FALLBACK_OK all players saved at the shortened deadline", flush=True)
        if expect_staggered:
            timing = read_autosave_timing(server)
            assert timing.deadline_nbt > 0, timing
            assert timing.early == timing.early_nbt == 0, timing
            print(
                "AUTOSAVE_PHASES_OK early and deadline work accounted separately",
                flush=True,
            )

            timing = check_early_retry(server, directory, players)

        for index, player in enumerate(players):
            player.set_level(server, index + 20)
        start = server.log_position()
        server.command("save-all flush", "Saved the game")
        saves = read_saves(server, start)
        assert sorted(save.name for save in saves) == expected_names, saves
        assert len({save.tick for save in saves}) == 1, saves
        for index, player in enumerate(players):
            player.assert_saved(directory, index + 20)
        if expect_staggered:
            assert read_autosave_timing(server) == timing
        print("MANUAL_SAVE_OK all players saved together", flush=True)

        leaving = players.pop()
        leaving.set_level(server, 37)
        server.command(f"player {leaving.name} kill", f"{leaving.name} left the game")
        server.wait_for(f"name={leaving.name} xp=37", 30)
        leaving.assert_saved(directory, 37)
        print("LOGOUT_SAVE_OK latest snapshot written on disconnect", flush=True)

        for player in players:
            player.set_level(server, 42)
    for player in players:
        player.assert_saved(directory, 42)
    print(
        "SHUTDOWN_SAVE_OK latest snapshots written for all online players", flush=True
    )

    with smoke_server(directory, "staggered-restart.log") as server:
        for player, level in [(players[0], 42), (leaving, 37)]:
            player.spawn(server)
            player.assert_loaded(server, level)
        print(
            "STAGGERED_RESTART_OK shutdown and logout snapshots both loaded", flush=True
        )


def read_saves(server: Console, start: int) -> list[PlayerSave]:
    log = server.read_log(start)
    return [
        PlayerSave(int(tick), name, int(xp))
        for tick, name, xp in re.findall(
            r"AUTOSAVE_TEST_PLAYER tick=(\d+) name=(\w+) xp=(\d+)", log
        )
    ]


def read_autosave_timing(server: Console) -> AutosaveTiming:
    line = server.command("takt status", "Last autosave:").string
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
    server: Console, directory: Path, remaining: int
) -> tuple[int, list[PlayerSave]]:
    start = server.log_position()
    request = directory / "ARM_TEST_AUTOSAVE"
    staged = request.with_suffix(".pending")
    try:
        staged.write_text(str(remaining), encoding="ascii")
        staged.replace(request)
        finished = server.wait_for("AUTOSAVE_TEST_END", 30)
    finally:
        staged.unlink(missing_ok=True)
        request.unlink(missing_ok=True)
    return int(finished.rsplit("tick=", 1)[1]), read_saves(server, start)


def check_registration(
    directory: Path, expect_spark: bool, expect_autosave: bool, expect_diagnostics: bool
) -> None:
    with smoke_server(directory, "registration.log") as server:
        before = server.log_position()
        server.command("takt status", r"Takt features \|")
        server.send("takt sample status")
        server.command("takt extensions takt_test probe", "Takt test command active")
        output = server.read_log(before)

        spark_state = "on (default)" if expect_spark else "off (missing spark)"
        autosave_state = "on (default)" if expect_autosave else "off (config)"
        assert f"integration.spark={spark_state}" in output, output
        assert f"mixin.autosave={autosave_state}" in output, output
        assert ("Spark:" in output) == expect_spark, output
        assert ("Takt autosaves:" in output) == expect_autosave, output
        assert "Takt test extension active" in output, output
        if expect_diagnostics:
            assert "No Takt sample has been recorded" in output, output
            server.command("takt sample start 12000 templates", "Takt sample scheduled")
            server.command("tick sprint 4", "Sprint completed")
            server.command(
                "takt sample status", r"Takt sample recording: [1-9]\d*/12000"
            )
        else:
            assert "mixin.diagnostics=off (config)" in output, output
            assert "takt sample status" in output and "<--[HERE]" in output, output
            assert "No Takt sample has been recorded" not in output, output
        assert "A Takt status contribution is unavailable" not in output, output
        assert "mixin.blockcontacts=" in output and "mixin.spawning=" in output, output
        assert (directory / "config" / "takt.properties").is_file()
    if expect_diagnostics:
        assert "SAMPLER_SHUTDOWN_OK" in server.read_log(), server.log
    print(
        f"REGISTRATION_OK Spark={expect_spark} autosave={expect_autosave} diagnostics={expect_diagnostics}",
        flush=True,
    )


def check_carpet(fixture: SmokeFixture) -> None:
    cases = (
        ("with-carpet", ("spark",), (), "on (default)"),
        ("no-carpet", ("spark", "carpet"), (), "off (missing carpet)"),
        (
            "no-networking",
            ("spark", "fabric-api"),
            ("integration.carpet=true",),
            "off (missing fabric-networking-api-v1)",
        ),
        ("disabled", ("spark",), ("integration.carpet=false",), "off (config)"),
    )
    for name, omit, settings, expected in cases:
        directory = fixture.prepare(
            name, omit=omit, settings=settings, login=name == "with-carpet"
        )
        with smoke_server(directory, "carpet.log") as server:
            status = server.command(
                "takt status integration.carpet", "integration.carpet="
            ).string
            assert f"integration.carpet={expected}" in status, status
            server.wait_for("Initialize the Fabric packet context for Carpet players")
            if name == "with-carpet":
                SmokePlayer("FakeSmoke").spawn(server)
                with login(directory, "LocalLogin"):
                    server.wait_for("LocalLogin joined the game")
                    players = server.command("list", "players online").string
                    assert "FakeSmoke" in players and "LocalLogin" in players, players
        print(f"CARPET_OK {name} {expected}", flush=True)


def check_config(fixture: SmokeFixture) -> None:
    directory = fixture.prepare("config")
    path = directory / "config/takt.properties"
    path.parent.mkdir()
    original = b"# Local settings\r\n# mixin.spawning=true\r\ncustom=keep\r\nmixin.autosave=flase"
    path.write_bytes(original)
    with smoke_server(directory, "config.log") as server:
        initial = path.read_bytes()
        assert initial.startswith(original + b"\n")
        assert initial.count(b"# mixin.spawning=") == 1
        assert b"# integration.carpet=true" in initial
        log = server.read_log()
        assert "Disabling mixin.autosave because its value 'flase' is invalid" in log
        server.send("takt status inactive")
        server.wait_for("mixin.autosave=off (invalid value)")
        server.send("takt status integration.spark")
        server.wait_for("integration.spark=off (missing spark)")
        server.send("takt status active")
        server.wait_for("mixin.spawning=on (default)")
        server.send("takt config check")
        server.wait_for('mixin.autosave off -> off (Invalid value "flase")')

        updated = initial.replace(b"flase", b"true")
        path.write_bytes(updated)
        before = server.log_position()
        server.send("takt config check")
        server.wait_for("Takt next restart")
        server.wait_for("mixin.autosave off -> on (config)")
        server.send("takt status mixin.autosave")
        server.wait_for("mixin.autosave=off (invalid value)")
        server.wait_for("Spread periodic player saves")
        output = server.read_log(before)
        assert "integration.spark" not in output and "mixin.spawning" not in output, (
            output
        )
        assert path.read_bytes() == updated
        server.send("takt status rule.netherfarm")
        server.wait_for("rule.netherfarm=off (default)")
        updated += b"rule.netherfarm=true\n"
        path.write_bytes(updated)
        server.send("takt config check")
        server.wait_for("rule.netherfarm off -> off (missing takt/farms directory)")
        farm = path.parent / "takt/farms/gold.properties"
        farm.parent.mkdir(parents=True)
        station = (
            "dimension=minecraft:the_nether\ncenterX=0\ncenterZ=0\nbelowRoofPercent=5\n"
        )
        farm.write_text(station + "roofY=bad\n", encoding="utf-8")
        server.send("takt config check")
        server.wait_for("rule.netherfarm off -> off (gold.properties: invalid roofY)")
        farm.write_text(station + "roofY=auto\n", encoding="utf-8")
        server.send("takt config check")
        server.wait_for("rule.netherfarm off -> on (config)")
    with smoke_server(directory, "config-restart.log") as server:
        assert path.read_bytes() == updated
        server.send("takt status")
        server.wait_for("mixin.autosave=on (config)")
        server.wait_for("Takt autosaves:")
        server.send("takt config check")
        server.wait_for("No pending changes")
        assert path.read_bytes() == updated
        server.send("takt status rule.netherfarm")
        server.wait_for("rule.netherfarm=on (config)")
        farm.write_text(station + "roofY=191\n", encoding="utf-8")
        server.send("takt config check")
        server.wait_for("rule.netherfarm on -> on (settings changed)")
        updated += b"mixin.spawning=maybe\n"
        path.write_bytes(updated)
        farm.write_text(station + "roofY=bad\n", encoding="utf-8")
        before = server.log_position()
        server.send("takt config check")
        server.wait_for('mixin.spawning on -> off (Invalid value "maybe")')
        server.wait_for("rule.netherfarm on -> off (gold.properties: invalid roofY)")
        server.send("takt status mixin.spawning")
        server.wait_for("mixin.spawning=on (default)")
        server.send("takt status rule.netherfarm")
        server.wait_for("rule.netherfarm=on (config)")
        preview = server.read_log(before)
        assert "Disabling mixin.spawning" not in preview, preview
        assert "Disabling rule.netherfarm" not in preview, preview
    with smoke_server(directory, "config-invalid-restart.log") as server:
        assert path.read_bytes() == updated
        server.send("takt status mixin.spawning")
        server.wait_for("mixin.spawning=off (invalid value)")
        server.send("takt status rule.netherfarm")
        server.wait_for("rule.netherfarm=off (gold.properties: invalid roofY)")
        server.send("takt config check")
        server.wait_for('mixin.spawning off -> off (Invalid value "maybe")')
        log = server.read_log()
        warning = "Disabling mixin.spawning because its value 'maybe' is invalid"
        assert log.count(warning) == 1
        assert log.count("Disabling rule.netherfarm because of invalid settings") == 1
    print(
        "CONFIG_OK invalid override, preview, restart and preserved settings",
        flush=True,
    )


class Scenario(Enum):
    SAVE = "save"
    ALL = "all"
    CARPET = "carpet"
    CONFIG = "config"
    REGISTRATION = "registration"
    STAGGERED = "staggered"
    VANILLA = "vanilla-periodic"
    FORCE_FAILURE = "force-failure"


class Arguments(argparse.Namespace):
    source: Path
    output: Path
    scenario: Scenario
    with_spark: bool
    without_autosave: bool
    without_diagnostics: bool


def parse_arguments() -> Arguments:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "source",
        type=Path,
        help="Local Fabric server with the Takt and test probe JARs",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=DEFAULT_OUTPUT,
        help="Parent directory for disposable servers",
    )
    modes = parser.add_mutually_exclusive_group()
    parser.set_defaults(scenario=Scenario.SAVE)
    for scenario in Scenario:
        if scenario != Scenario.SAVE:
            modes.add_argument(
                f"--{scenario.value}",
                dest="scenario",
                action="store_const",
                const=scenario,
            )
    parser.add_argument("--with-spark", action="store_true")
    parser.add_argument("--without-autosave", action="store_true")
    parser.add_argument("--without-diagnostics", action="store_true")
    args = parser.parse_args(namespace=Arguments())
    registration = args.with_spark or args.without_autosave or args.without_diagnostics
    if registration and args.scenario not in (Scenario.REGISTRATION, Scenario.ALL):
        parser.error("Registration options require --registration or --all")
    return args


def run_registration(fixture: SmokeFixture, args: Arguments) -> None:
    settings: list[str] = []
    if args.without_autosave:
        settings.append("mixin.autosave=false")
    if args.without_diagnostics:
        settings.append("mixin.diagnostics=false")
    directory = fixture.prepare("registration", omit=(), settings=tuple(settings))
    check_registration(
        directory,
        expect_spark=args.with_spark,
        expect_autosave=not args.without_autosave,
        expect_diagnostics=not args.without_diagnostics,
    )
    if args.scenario == Scenario.ALL and not args.without_diagnostics:
        disabled = fixture.prepare(
            "no-diagnostics", settings=("mixin.diagnostics=false",)
        )
        check_registration(
            disabled, expect_spark=False, expect_autosave=True, expect_diagnostics=False
        )


def main() -> None:
    args = parse_arguments()
    fixture = SmokeFixture.load(args.source, args.output, with_spark=args.with_spark)
    scenario = args.scenario
    if scenario in (Scenario.ALL, Scenario.CARPET):
        check_carpet(fixture)
    if scenario in (Scenario.ALL, Scenario.CONFIG):
        check_config(fixture)
    if scenario in (Scenario.ALL, Scenario.REGISTRATION):
        run_registration(fixture, args)
    if scenario in (Scenario.ALL, Scenario.STAGGERED):
        check_staggered(fixture.prepare("staggered"), expect_staggered=True)
    if scenario in (Scenario.ALL, Scenario.VANILLA):
        directory = fixture.prepare("vanilla", settings=("mixin.autosave=false",))
        check_staggered(directory, expect_staggered=False)
    if scenario in (Scenario.ALL, Scenario.FORCE_FAILURE):
        check_save_rotation(fixture.prepare("forced-failure"), test_failure=True)
    if scenario == Scenario.SAVE:
        check_save_rotation(fixture.prepare("save"), test_failure=False)


if __name__ == "__main__":
    main()
