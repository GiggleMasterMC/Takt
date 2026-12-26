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

from local_server import configure_server, local_server, start_process
from server_benchmark import apply_local_settings


CHILD = """
import sys
from time import sleep

mode = sys.argv[1]
if mode == "early":
    print("startup failed")
    sys.exit(7)
if mode == "silent":
    sleep(30)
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
    def test_benchmark_overrides_only_local_settings(self) -> None:
        root = Path(self.enterContext(TemporaryDirectory()))
        path = root / "server.properties"
        path.write_text(
            "# fixture\nserver-ip=example.invalid\nenable-query=true\nlevel-seed=42\n",
            encoding="utf-8",
        )
        apply_local_settings(root)
        first = path.read_text(encoding="utf-8")
        apply_local_settings(root)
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
        root = Path(self.enterContext(TemporaryDirectory()))
        configure_server(root, {"white-list": "false"}, distance=3, port=25432)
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
        self.root = Path(self.enterContext(TemporaryDirectory()))
        self.log = self.root / "console.log"
        self.processes: list[subprocess.Popen[str]] = []
        self.enterContext(patch("local_server.start_process", self.start_child))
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

    def command(self, mode: str = "normal") -> tuple[str, ...]:
        return sys.executable, "-u", "-c", CHILD, mode

    def test_commands_and_shutdown(self) -> None:
        with local_server(self.root, self.command(), self.log.name) as server:
            server.command("before", "response: before")
            start = server.log_position()
            server.command("after", "response: after")
            self.assertEqual(server.read_log(start), "response: after\n")
        self.assertTrue(self.log.read_text().endswith("stopping\n"))

    def test_startup_timeout(self) -> None:
        with self.assertRaisesRegex(TimeoutError, "startup"):
            with local_server(
                self.root, self.command("silent"), self.log.name, startup_timeout=0.1
            ):
                self.fail("Server never became ready")

    def test_early_exit(self) -> None:
        with self.assertRaisesRegex(RuntimeError, "startup"):
            with local_server(self.root, self.command("early"), self.log.name):
                self.fail("Startup failed")
        self.assertIn("startup failed", self.log.read_text())

    def test_command_timeout(self) -> None:
        with self.assertRaisesRegex(TimeoutError, "absent.*ping"):
            with local_server(self.root, self.command(), self.log.name) as server:
                server.command("ping", "absent", 0.1)

    def test_failed_scenario(self) -> None:
        with self.assertRaisesRegex(AssertionError, "scenario failed"):
            with local_server(self.root, self.command(), self.log.name):
                raise AssertionError("scenario failed")

    def test_failed_launch_cleanup(self) -> None:
        @contextmanager
        def fail_on_exit() -> Generator[None]:
            yield
            raise RuntimeError("affinity restore failed")

        with self.assertRaisesRegex(RuntimeError, "affinity restore failed"):
            with local_server(
                self.root, self.command(), self.log.name, launch_context=fail_on_exit()
            ):
                self.fail("Launch context failed")

    def test_shutdown_timeout(self) -> None:
        with self.assertRaisesRegex(TimeoutError, "stop"):
            with local_server(
                self.root, self.command("hang"), self.log.name, shutdown_timeout=0.1
            ):
                pass

    def test_shutdown_exit_code(self) -> None:
        with self.assertRaisesRegex(RuntimeError, "exited with 9"):
            with local_server(self.root, self.command("error"), self.log.name):
                pass

    def test_log_write_failure_during_shutdown(self) -> None:
        class BrokenLog(StringIO):
            def write(self, text: str) -> int:
                if "stopping" in text:
                    raise OSError("full disk")
                return super().write(text)

        with patch.object(Path, "open", return_value=BrokenLog()):
            with self.assertRaisesRegex(RuntimeError, "console.log"):
                with local_server(self.root, self.command(), self.log.name):
                    pass
