"""Run smoke scenarios against fresh copies of a local Fabric server"""

import argparse
import re
from pathlib import Path
from typing import cast
from uuid import uuid4

from smoke_login import login
from smoke_player import SmokePlayer, player_data
from smoke_server import Console, prepare, smoke_server


def check(directory: Path, test_failure: bool) -> None:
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
            failure_marker.touch(exist_ok=False)
            try:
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
            finally:
                failure_marker.unlink(missing_ok=True)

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


def check_staggered(directory: Path, expect_staggered: bool) -> None:
    prefix = f"Save{uuid4().hex[:8]}"
    players = [SmokePlayer(f"{prefix}{letter}") for letter in "ABCDEF"]
    expected_names = sorted(player.name for player in players)
    with smoke_server(directory, "staggered-save.log") as server:
        for index, player in enumerate(players):
            player.spawn(server)
            player.set_level(server, index + 7)

        deadline, saves = run_autosave(server, directory, 10)
        assert sorted(name for _, name, _ in saves) == expected_names, saves
        ticks = sorted(tick for tick, _, _ in saves)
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
        timing: tuple[float, ...] = ()
        if expect_staggered:
            timing = read_autosave_timing(server)
            assert timing[1] == 0 and timing[4] >= timing[5] > 0, timing

        # A shortened countdown leaves no lead time and exercises the deadline fallback
        deadline, saves = run_autosave(server, directory, 1)
        assert sorted(name for _, name, _ in saves) == expected_names, saves
        assert all(tick == deadline for tick, _, _ in saves), saves
        print("FALLBACK_OK all players saved at the shortened deadline", flush=True)
        if expect_staggered:
            timing = read_autosave_timing(server)
            assert timing[1] > 0 and timing[4:] == (0, 0), timing
            print(
                "AUTOSAVE_PHASES_OK early and deadline work accounted separately",
                flush=True,
            )

            retrying = players[0]
            current = retrying.save_file(directory)
            previous = player_data(current)
            retrying.set_level(server, 18)
            retry_marker = directory / "FAIL_NEXT_PLAYER_FORCE"
            retry_marker.touch(exist_ok=False)
            try:
                deadline, saves = run_autosave(server, directory, 10)
                retry_ticks = [tick for tick, name, _ in saves if name == retrying.name]
                assert retry_ticks == [deadline - len(players), deadline], saves
                assert not retry_marker.exists()
                retrying.assert_saved(directory, 18)
                assert player_data(current.with_suffix(".dat_old")) == previous
                assert_no_temporary_save(current)
                timing = read_autosave_timing(server)
                assert timing[1] > 0 and timing[5] > 0, timing
                print(
                    "EARLY_SAVE_RETRY_OK failed early write persisted by the deadline",
                    flush=True,
                )
            finally:
                retry_marker.unlink(missing_ok=True)

        for index, player in enumerate(players):
            player.set_level(server, index + 20)
        start = len(server.log.read_text(encoding="utf-8"))
        server.command("save-all flush", "Saved the game")
        saves = read_saves(server, start)
        assert sorted(name for _, name, _ in saves) == expected_names, saves
        assert len({tick for tick, _, _ in saves}) == 1, saves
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


def read_saves(server: Console, start: int) -> list[tuple[int, str, int]]:
    log = server.log.read_text(encoding="utf-8")[start:]
    return [
        (int(tick), name, int(xp))
        for tick, name, xp in re.findall(
            r"AUTOSAVE_TEST_PLAYER tick=(\d+) name=(\w+) xp=(\d+)", log
        )
    ]


def read_autosave_timing(server: Console) -> tuple[float, ...]:
    line = server.command("takt status", "Last autosave:").string
    match = re.search(
        r"deadline ([\d.]+) ms \(player NBT ([\d.]+) ms, chunk saves ([\d.]+) ms, "
        r"other ([\d.]+) ms\) \| early player saves ([\d.]+) ms \(NBT ([\d.]+) ms\)",
        line,
    )
    assert match, line
    milliseconds = tuple(map(float, match.groups()))
    deadline, nbt, chunks, other, *_ = milliseconds
    assert deadline > 0 and chunks > 0 and other > 0, line
    assert abs(deadline - nbt - chunks - other) <= 0.021, line
    return milliseconds


def run_autosave(
    server: Console, directory: Path, remaining: int
) -> tuple[int, list[tuple[int, str, int]]]:
    log = server.log
    start = len(log.read_text(encoding="utf-8"))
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
        before = len(server.log.read_text(encoding="utf-8"))
        server.command("takt status", r"Takt features \|")
        server.send("takt sample status")
        server.command("takt extensions takt_test probe", "Takt test command active")
        output = server.log.read_text(encoding="utf-8")[before:]

        spark_state = "on (default)" if expect_spark else "off (missing spark)"
        autosave_state = "on (default)" if expect_autosave else "off (config)"
        assert f"integration.spark={spark_state}" in output, output
        assert f"mixin.autosave={autosave_state}" in output, output
        assert ("Spark:" in output) == expect_spark, output
        assert ("Takt autosaves:" in output) == expect_autosave, output
        assert "Takt test extension active" in output, output
        if expect_diagnostics:
            assert "No Takt sample has been recorded" in output, output
        else:
            assert "mixin.diagnostics=off (config)" in output, output
            assert "takt sample status" in output and "<--[HERE]" in output, output
            assert "No Takt sample has been recorded" not in output, output
        assert "A Takt status contribution is unavailable" not in output, output
        assert "mixin.blockcontacts=" in output and "mixin.spawning=" in output, output
        assert (directory / "config" / "takt.properties").is_file()
        print(
            f"REGISTRATION_OK Spark={expect_spark} autosave={expect_autosave}",
            flush=True,
        )


def check_carpet(source: Path) -> None:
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
        directory = prepare(
            source, name, omit=omit, settings=settings, login=name == "with-carpet"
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


def check_config(source: Path) -> None:
    directory = prepare(source, "config", omit=("spark",))
    path = directory / "config/takt.properties"
    path.parent.mkdir()
    original = b"# Local settings\r\n# mixin.spawning=true\r\ncustom=keep\r\nmixin.autosave=flase"
    path.write_bytes(original)
    with smoke_server(directory, "config.log") as server:
        initial = path.read_bytes()
        assert initial.startswith(original + b"\n")
        assert initial.count(b"# mixin.spawning=") == 1
        assert b"# integration.carpet=true" in initial
        log = server.log.read_text(encoding="utf-8")
        assert "Disabling mixin.autosave because its value 'flase' is invalid" in log
        server.send("takt status inactive")
        server.wait_for("mixin.autosave=off (invalid value)")
        server.send("takt status active")
        server.wait_for("mixin.spawning=on (default)")
        server.send("takt config check")
        server.wait_for('mixin.autosave off -> off (Invalid value "flase")')

        updated = initial.replace(b"flase", b"true")
        path.write_bytes(updated)
        before = len(server.log.read_text(encoding="utf-8"))
        server.send("takt config check")
        server.wait_for("Takt next restart")
        server.wait_for("mixin.autosave off -> on (config)")
        server.send("takt status mixin.autosave")
        server.wait_for("mixin.autosave=off (invalid value)")
        server.wait_for("Spread periodic player saves")
        output = server.log.read_text(encoding="utf-8")[before:]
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
    print(
        "CONFIG_OK invalid override, preview, restart and preserved settings",
        flush=True,
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "source",
        type=Path,
        help="Local Fabric server with the Takt and test probe JARs",
    )
    modes = parser.add_mutually_exclusive_group()
    for mode in (
        "all",
        "carpet",
        "config",
        "registration",
        "staggered",
        "vanilla-periodic",
        "force-failure",
    ):
        modes.add_argument(f"--{mode}", action="store_true")
    parser.add_argument("--with-spark", action="store_true")
    parser.add_argument("--without-autosave", action="store_true")
    parser.add_argument("--without-diagnostics", action="store_true")
    args = parser.parse_args()
    source = cast(Path, args.source).resolve(strict=True)
    if (args.with_spark or args.without_autosave or args.without_diagnostics) and not (
        args.registration or args.all
    ):
        parser.error("Registration options require --registration or --all")
    if args.all or args.carpet:
        check_carpet(source)
    if args.all or args.config:
        check_config(source)
    if args.all or args.registration:
        settings: list[str] = []
        if args.without_autosave:
            settings.append("mixin.autosave=false")
        if args.without_diagnostics:
            settings.append("mixin.diagnostics=false")
        directory = prepare(
            source,
            "registration",
            omit=() if args.with_spark else ("spark",),
            settings=tuple(settings),
        )
        check_registration(
            directory,
            args.with_spark,
            not args.without_autosave,
            not args.without_diagnostics,
        )
        if args.all and not args.without_diagnostics:
            disabled = prepare(
                source,
                "no-diagnostics",
                omit=("spark",),
                settings=("mixin.diagnostics=false",),
            )
            check_registration(disabled, False, True, False)
    if args.all or args.staggered:
        check_staggered(prepare(source, "staggered", omit=("spark",)), True)
    if args.all or args.vanilla_periodic:
        directory = prepare(
            source, "vanilla", omit=("spark",), settings=("mixin.autosave=false",)
        )
        check_staggered(directory, False)
    if args.all or args.force_failure:
        check(prepare(source, "forced-failure", omit=("spark",)), True)
    elif not (
        args.carpet
        or args.config
        or args.registration
        or args.staggered
        or args.vanilla_periodic
    ):
        check(prepare(source, "save", omit=("spark",)), False)


if __name__ == "__main__":
    main()
