import gzip
import json
import os
import queue
import re
import struct
import subprocess
import sys
import threading
import time
from pathlib import Path
from uuid import uuid4


TEST_PLAYER = "AutosaveCheck"


class LocalServer:
    def __init__(self, directory, log_name):
        self.log = (directory / log_name).open("w", encoding="utf-8")
        self.lines = queue.Queue()
        java_home = os.environ.get("JAVA_HOME")
        java_name = "java.exe" if os.name == "nt" else "java"
        java = Path(java_home, "bin", java_name) if java_home else java_name
        self.process = subprocess.Popen(
            [
                java,
                "-Xms256m",
                "-Xmx1536m",
                "-XX:ActiveProcessorCount=4",
                "-jar",
                "fabric-server-launcher.jar",
                "nogui",
            ],
            cwd=directory,
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            encoding="utf-8",
            errors="replace",
            creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
        )
        self.reader = threading.Thread(target=self.read_output, daemon=True)
        self.reader.start()

    def read_output(self):
        for line in self.process.stdout:
            self.log.write(line)
            self.log.flush()
            self.lines.put(line)
        self.lines.put(None)

    def wait_for(self, substring, timeout=120):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            try:
                line = self.lines.get(timeout=deadline - time.monotonic())
            except queue.Empty:
                break
            if line is None:
                raise RuntimeError(
                    f"Minecraft exited before {substring!r}. Check {self.log.name}"
                )
            if substring in line:
                return line.strip()
        raise TimeoutError(
            f"Timed out waiting for {substring!r}. Check {self.log.name}"
        )

    def command(self, command, expected):
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()
        return self.wait_for(expected, 30)

    def stop(self):
        self.command("stop", "Saving players")
        code = self.process.wait(timeout=60)
        if code:
            raise RuntimeError(f"Minecraft exited with {code}. Check {self.log.name}")

    def __enter__(self):
        return self

    def __exit__(self, error_type, error, traceback):
        if self.process.poll() is None:
            self.process.kill()
            self.process.wait(timeout=15)
        self.reader.join(timeout=5)
        self.log.close()


def player_data(path):
    encoded = path.read_bytes()
    raw = gzip.decompress(encoded)
    assert raw[0] == 10 and b"XpLevel" in raw, path
    return encoded


def check(directory, test_failure):
    world = directory / "world/players/data"
    failure_marker = directory / "FAIL_PLAYER_FORCE"
    with LocalServer(directory, "first-start.log") as server:
        server.wait_for("For help, type")
        server.command(f"player {TEST_PLAYER} spawn", f"{TEST_PLAYER} joined the game")
        server.command(
            f"experience set {TEST_PLAYER} 7 levels", "Set 7 experience levels"
        )
        server.command("save-all", "Saved the game")
        (current,) = world.glob("*.dat")
        backup = current.with_suffix(".dat_old")
        first = player_data(current)

        server.command(
            f"experience set {TEST_PLAYER} 11 levels", "Set 11 experience levels"
        )
        server.command("save-all", "Saved the game")
        second = player_data(current)
        assert second != first and player_data(backup) == first
        print(
            f"BACKUP_OK player data {len(second)} bytes, previous save preserved",
            flush=True,
        )

        if test_failure:
            failure_marker.touch(exist_ok=False)
            try:
                server.command(
                    f"experience set {TEST_PLAYER} 15 levels",
                    "Set 15 experience levels",
                )
                server.command(
                    "save-all", f"Failed to save player data for {TEST_PLAYER}"
                )
                server.wait_for("Saved the game", 30)
                assert player_data(current) == second and player_data(backup) == first
                print(
                    "FORCED_IO_FAILURE_OK both persistent files unchanged", flush=True
                )
            finally:
                failure_marker.unlink()

        server.command(
            f"experience set {TEST_PLAYER} 17 levels", "Set 17 experience levels"
        )
        server.stop()
        assert player_data(current) != second and player_data(backup) == second
        print("SHUTDOWN_SAVE_OK previous save rotated, stop state stored", flush=True)

    with LocalServer(directory, "restart.log") as server:
        server.wait_for("For help, type")
        server.command(f"player {TEST_PLAYER} spawn", f"{TEST_PLAYER} joined the game")
        line = server.command(
            f"experience query {TEST_PLAYER} levels", "experience level"
        )
        assert " 17 " in line, line
        print(f"RESTART_READ_OK {line}", flush=True)
        server.stop()


def check_staggered(directory, expect_staggered):
    prefix = f"RgTest{uuid4().hex[:8]}"
    names = [f"{prefix}{letter}" for letter in "ABCDEF"]
    with LocalServer(directory, "staggered-save.log") as server:
        server.wait_for("For help, type")
        for index, name in enumerate(names):
            server.command(f"player {name} spawn", f"{name} joined the game")
            server.command(
                f"experience set {name} {index + 7} levels",
                f"Set {index + 7} experience levels",
            )

        deadline, saves = run_autosave(server, directory, 10)
        assert sorted(name for _, name, _ in saves) == sorted(names), saves
        ticks = sorted(tick for tick, _, _ in saves)
        expected_ticks = (
            list(range(deadline - len(names), deadline))
            if expect_staggered
            else [deadline] * len(names)
        )
        assert ticks == expected_ticks, (ticks, expected_ticks)
        for index, name in enumerate(names):
            assert persisted_experience(directory, name) == index + 7, name
        print(
            f"AUTOSAVE_OK {len(names)} players saved on ticks {ticks}, world autosave tick {deadline}",
            flush=True,
        )
        if expect_staggered:
            timing = read_autosave_timing(server)
            assert timing[1] == 0 and timing[4] >= timing[5] > 0, timing

        # A shortened countdown leaves no lead time and exercises the deadline fallback
        deadline, saves = run_autosave(server, directory, 1)
        assert sorted(name for _, name, _ in saves) == sorted(names), saves
        assert all(tick == deadline for tick, _, _ in saves), saves
        print("FALLBACK_OK all players saved at the shortened deadline", flush=True)
        if expect_staggered:
            timing = read_autosave_timing(server)
            assert timing[1] > 0 and timing[4:] == (0, 0), timing
            print(
                "AUTOSAVE_PHASES_OK early and deadline work accounted separately",
                flush=True,
            )

            server.command(
                f"experience set {names[0]} 18 levels", "Set 18 experience levels"
            )
            retry_marker = directory / "FAIL_NEXT_PLAYER_FORCE"
            retry_marker.touch(exist_ok=False)
            try:
                deadline, saves = run_autosave(server, directory, 10)
                retry_ticks = [tick for tick, name, _ in saves if name == names[0]]
                assert retry_ticks == [deadline - len(names), deadline], saves
                assert not retry_marker.exists()
                assert persisted_experience(directory, names[0]) == 18
                timing = read_autosave_timing(server)
                assert timing[1] > 0 and timing[5] > 0, timing
                print(
                    "EARLY_SAVE_RETRY_OK failed early write persisted by the deadline",
                    flush=True,
                )
            finally:
                retry_marker.unlink(missing_ok=True)

        for index, name in enumerate(names):
            server.command(
                f"experience set {name} {index + 20} levels",
                f"Set {index + 20} experience levels",
            )
        start = len(Path(server.log.name).read_text(encoding="utf-8"))
        server.command("save-all flush", "Saved the game")
        saves = read_saves(server, start)
        assert sorted(name for _, name, _ in saves) == sorted(names), saves
        assert len({tick for tick, _, _ in saves}) == 1, saves
        for index, name in enumerate(names):
            assert persisted_experience(directory, name) == index + 20, name
        if expect_staggered:
            assert read_autosave_timing(server) == timing
        print("MANUAL_SAVE_OK all players saved together", flush=True)

        leaving = names.pop()
        server.command(
            f"experience set {leaving} 37 levels", "Set 37 experience levels"
        )
        server.command(f"player {leaving} kill", f"{leaving} left the game")
        server.wait_for(f"name={leaving} xp=37", 30)
        assert persisted_experience(directory, leaving) == 37
        print("LOGOUT_SAVE_OK latest snapshot written on disconnect", flush=True)

        for name in names:
            server.command(
                f"experience set {name} 42 levels", "Set 42 experience levels"
            )
        server.stop()
        for name in names:
            assert persisted_experience(directory, name) == 42, name
        print(
            "SHUTDOWN_SAVE_OK latest snapshots written for all online players",
            flush=True,
        )

    with LocalServer(directory, "staggered-restart.log") as server:
        server.wait_for("For help, type")
        for name, level in [(names[0], 42), (leaving, 37)]:
            server.command(f"player {name} spawn", f"{name} joined the game")
            assert f" {level} " in server.command(
                f"experience query {name} levels", "experience level"
            )
        server.stop()
        print(
            "STAGGERED_RESTART_OK shutdown and logout snapshots both loaded", flush=True
        )


def read_saves(server, start):
    log = Path(server.log.name).read_text(encoding="utf-8")[start:]
    return [
        (int(tick), name, int(xp))
        for tick, name, xp in re.findall(
            r"AUTOSAVE_TEST_PLAYER tick=(\d+) name=(\w+) xp=(\d+)", log
        )
    ]


def read_autosave_timing(server):
    line = server.command("takt status", "Last autosave:")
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


def run_autosave(server, directory, remaining):
    log = Path(server.log.name)
    start = len(log.read_text(encoding="utf-8"))
    request = directory / "ARM_TEST_AUTOSAVE"
    staged = request.with_suffix(".pending")
    staged.write_text(str(remaining), encoding="ascii")
    staged.replace(request)
    finished = server.wait_for("AUTOSAVE_TEST_END", 30)
    return int(finished.rsplit("tick=", 1)[1]), read_saves(server, start)


def persisted_experience(directory, name):
    profiles = json.loads((directory / "usercache.json").read_text(encoding="utf-8"))
    player = next(profile["uuid"] for profile in profiles if profile["name"] == name)
    data = gzip.decompress(player_data(directory / f"world/players/data/{player}.dat"))
    tag = b"\x03\x00\x07XpLevel"
    return struct.unpack_from(">i", data, data.index(tag) + len(tag))[0]


def check_registration(directory, expect_spark, expect_autosave):
    with LocalServer(directory, "registration.log") as server:
        server.wait_for("For help, type")
        before = len(Path(server.log.name).read_text(encoding="utf-8"))
        features = server.command("takt status", "Takt features:")
        server.command("say Registration check complete", "Registration check complete")
        output = Path(server.log.name).read_text(encoding="utf-8")[before:]

        spark_state = "on" if expect_spark else "off (mod absent)"
        autosave_state = "on" if expect_autosave else "off (config)"
        assert f"integration.spark={spark_state}" in features, features
        assert f"mixin.autosave={autosave_state}" in features, features
        assert ("Spark:" in output) == expect_spark, output
        assert ("Takt autosaves:" in output) == expect_autosave, output
        assert "Takt test extension active" in output, output
        assert "A Takt status contribution is unavailable" not in output, output
        server.command("takt extensions takt_test probe", "Takt test command active")
        assert "mixin.blockcontacts=" in features and "mixin.spawning=" in features, features
        assert (directory / "config" / "takt.properties").is_file()
        server.stop()
        print(f"REGISTRATION_OK Spark={expect_spark} autosave={expect_autosave}", flush=True)


if __name__ == "__main__":
    directory = Path(sys.argv[1]).resolve(strict=True)
    if "--registration" in sys.argv[2:]:
        check_registration(
            directory, "--with-spark" in sys.argv[2:], "--without-autosave" not in sys.argv[2:]
        )
    elif "--staggered" in sys.argv[2:] or "--vanilla-periodic" in sys.argv[2:]:
        check_staggered(directory, "--staggered" in sys.argv[2:])
    else:
        check(directory, "--force-failure" in sys.argv[2:])
