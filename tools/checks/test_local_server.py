"""Exercise the server process and its pipes with a small local child"""

from collections.abc import Generator, Sequence
from contextlib import contextmanager
from io import StringIO
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from tools.benchmark.platform import configure_mods
from tools.server import Console, Fixture, Server, ServerConfig
from tools.server.config import LOCAL
from tools.server.server import start_process


CHILD = """
import sys
import tempfile
from pathlib import Path
from time import sleep

assert Path(tempfile.gettempdir()).resolve() == (Path.cwd() / "tmp").resolve()
mode = sys.argv[1]
if mode == "early":
    print("startup failed")
    sys.exit(7)
if mode == "silent":
    sleep(30)
if mode == "templates":
    print("Checked 500/12023 pack templates, converted 401")
    print("Checked 1000/12023 pack templates, converted 860")
print("For help, type help")
for command in sys.stdin:
    if command.strip() == "stop":
        if mode == "hang":
            sleep(30)
        print("stopping")
        sys.exit(9 if mode == "error" else 0)
    print("response:", command.strip())
"""


class ServerSettingsTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))

    def test_benchmark_overrides_only_local_settings(self) -> None:
        root = self.root
        path = root / "server.properties"
        path.write_text(
            "# fixture\nserver-ip=example.invalid\nenable-query=true\nlevel-seed=42\n",
            encoding="utf-8",
        )
        ServerConfig(simulation_distance=4).configure(root, {}, 0)
        configure_mods(root)
        first = path.read_text(encoding="utf-8")
        ServerConfig(simulation_distance=4).configure(root, {}, 0)
        configure_mods(root)
        self.assertEqual(path.read_text(encoding="utf-8"), first)
        self.assertIn("# fixture\nlevel-seed=42\n", first)
        self.assertEqual(first.count("server-ip="), 1)
        self.assertIn("server-ip=127.0.0.1\n", first)
        self.assertIn("server-port=0\n", first)
        self.assertIn("enable-query=false\n", first)
        self.assertIn("simulation-distance=4\n", first)
        voice = root / "config/voicechat/voicechat-server.properties"
        self.assertRegex(
            voice.read_text(encoding="utf-8"),
            r"port=(\d+)\nvoice_host=127\.0\.0\.1:\1\n",
        )

    def test_login_server_keeps_its_port_and_distance(self) -> None:
        root = self.root
        ServerConfig(view_distance=3, simulation_distance=3).configure(
            root, {"white-list": "false"}, 25432
        )
        text = (root / "server.properties").read_text(encoding="utf-8")
        for line in (
            "server-port=25432",
            "server-ip=127.0.0.1",
            "view-distance=3",
            "simulation-distance=3",
            "white-list=false",
        ):
            self.assertIn(line, text.splitlines())


class LocalServerTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))
        self.enterContext(patch("tools.server.server.LOCAL", self.root))
        self.source = self.root / "source"
        self.source.mkdir()
        (self.source / "world.txt").write_text("fresh")
        self.fixture = Fixture(self.source)
        self.logs = self.root / "results"
        self.log = self.logs / "console-1.log"
        self.processes: list[subprocess.Popen[str]] = []
        self.enterContext(patch("tools.server.server.start_process", self.start_child))
        self.addCleanup(self.check_cleanup)

    def start_child(
        self, directory: Path, command: Sequence[str | Path]
    ) -> subprocess.Popen[str]:
        child = start_process(directory, command)
        self.processes.append(child)
        return child

    def check_cleanup(self) -> None:
        for process in self.processes:
            self.assertIsNotNone(process.poll())
            self.assertTrue(process.stdin and process.stdin.closed)
            self.assertTrue(process.stdout and process.stdout.closed)

    def server(self, mode: str = "normal", *, keep: bool = False) -> Server:
        command = (sys.executable, "-u", "-c", CHILD, mode)
        self.enterContext(patch.object(ServerConfig, "command", return_value=command))
        config = ServerConfig(
            startup_timeout=0.1 if mode == "silent" else 10,
            shutdown_timeout=0.1 if mode == "hang" else 10,
        )
        return Server(self.fixture, config, results=self.logs, keep=keep)

    def test_commands_and_shutdown(self) -> None:
        with self.server() as server:
            directory = server.directory
            console = server.start()
            console.query("before", "response: before")
            start = console.log_position()
            console.query("after", "response: after")
            self.assertEqual(console.read_log(start), "response: after\n")
        self.assertTrue(self.log.read_text().endswith("stopping\n"))
        self.assertFalse(directory.exists())

    def test_restart_reuses_world_but_new_instance_starts_fresh(self) -> None:
        with self.server() as server:
            server.start()
            world = server.directory / "world.txt"
            world.write_text("changed")
            self.assertTrue(server.running)
            server.restart()
            self.assertEqual(world.read_text(), "changed")
            self.assertEqual(len(self.processes), 2)
            server.stop()
            self.assertFalse(server.running)
        with self.server() as other:
            self.assertEqual((other.directory / "world.txt").read_text(), "fresh")
        self.assertFalse(world.exists())
        self.assertEqual([p.name for p in self.source.iterdir()], ["world.txt"])

    def test_stale_output_does_not_answer_query(self) -> None:
        with self.server() as server:
            console = server.start()
            server.command("stale")
            server.command("marker")
            # Leave both lines in the queue until the next query
            from time import monotonic, sleep

            deadline = monotonic() + 5
            while "marker" not in console.read_log():
                if monotonic() >= deadline:
                    self.fail("missing marker")
                sleep(0.01)
            self.assertEqual(
                console.query("fresh", "response:").string, "response: fresh"
            )

    def test_interruption_and_partial_copy(self) -> None:
        with self.assertRaises(KeyboardInterrupt):
            with self.server() as server:
                server.start()
                raise KeyboardInterrupt
        self.assertEqual(list((self.root / "runs").iterdir()), [])
        broken = Fixture(self.source, ("world.txt", "missing"))
        with self.assertRaises(FileNotFoundError):
            with Server(broken):
                self.fail("incomplete fixture")
        self.assertEqual(list((self.root / "runs").iterdir()), [])

    def test_results_cannot_modify_the_fixture(self) -> None:
        with self.assertRaisesRegex(ValueError, "outside the source fixture"):
            with Server(self.fixture, results=self.source / "reports"):
                self.fail("overlapping results")
        self.assertFalse((self.source / "reports").exists())

    def test_keep_only_when_requested(self) -> None:
        with self.server(keep=True) as server:
            path = server.directory
        self.assertTrue(path.is_dir())

    def test_startup_timeout(self) -> None:
        with self.assertRaisesRegex(TimeoutError, "startup"):
            with self.server("silent") as server:
                server.start()
        self.assertEqual(list((self.root / "runs").iterdir()), [])

    def test_template_progress_renews_startup_wait_until_ready(self) -> None:
        with self.server("templates") as server:
            with patch.object(
                Console, "expect", autospec=True, side_effect=Console.expect
            ) as wait:
                server.start()
                self.assertEqual(wait.call_count, 3)
                for call in wait.call_args_list:
                    self.assertEqual(call.args[2], server.config.startup_timeout)

    def test_early_exit(self) -> None:
        with self.assertRaisesRegex(RuntimeError, "startup"):
            with self.server("early") as server:
                server.start()
        self.assertIn("startup failed", self.log.read_text())

    def test_command_timeout(self) -> None:
        with self.assertRaisesRegex(TimeoutError, "absent.*ping"):
            with self.server() as server:
                server.start().query("ping", "absent", 0.1)

    def test_failed_scenario(self) -> None:
        with self.assertRaisesRegex(AssertionError, "scenario failed"):
            with self.server() as server:
                server.start()
                raise AssertionError("scenario failed")

    def test_failed_launch_cleanup(self) -> None:
        @contextmanager
        def fail_on_exit() -> Generator[None]:
            yield
            raise RuntimeError("affinity restore failed")

        with self.assertRaisesRegex(RuntimeError, "affinity restore failed"):
            with self.server() as server:
                server.start(launch_context=fail_on_exit())

    def test_shutdown_timeout(self) -> None:
        with self.assertRaisesRegex(TimeoutError, "stop"):
            with self.server("hang") as server:
                server.start()

    def test_shutdown_exit_code(self) -> None:
        with self.assertRaisesRegex(RuntimeError, "exited with 9"):
            with self.server("error") as server:
                server.start()

    def test_log_write_failure_during_shutdown(self) -> None:
        class BrokenLog(StringIO):
            def write(self, text: str) -> int:
                if "stopping" in text:
                    raise OSError("full disk")
                return super().write(text)

        with self.assertRaisesRegex(RuntimeError, "console-1.log"):
            with self.server() as server:
                with patch(
                    "tools.server.console.open", return_value=BrokenLog(), create=True
                ):
                    server.start()
                    server.stop()
