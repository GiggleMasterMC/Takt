"""Run one local server and stream its console to a log and a command queue"""

import os
import re
import socket
import subprocess
from collections.abc import Generator, Mapping, Sequence
from contextlib import AbstractContextManager, contextmanager, nullcontext
from pathlib import Path
from queue import Empty, SimpleQueue
from threading import Thread
from time import monotonic


LOOPBACK = "127.0.0.1"


def local_port(kind: socket.SocketKind = socket.SOCK_STREAM) -> int:
    with socket.socket(socket.AF_INET, kind) as probe:
        probe.bind((LOOPBACK, 0))
        return probe.getsockname()[1]


def write_properties(path: Path, overrides: Mapping[str, str | int]) -> None:
    lines = path.read_text(encoding="utf-8").splitlines() if path.exists() else []
    kept = [line for line in lines if line.partition("=")[0].strip() not in overrides]
    kept.extend(f"{key}={value}" for key, value in overrides.items())
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(kept) + "\n", encoding="utf-8")


def configure_server(
    directory: Path, settings: Mapping[str, str | int], *, distance: int, port: int = 0
) -> None:
    write_properties(
        directory / "server.properties",
        {
            **settings,
            "server-ip": LOOPBACK,
            "server-port": port,
            "online-mode": "false",
            "enable-rcon": "false",
            "enable-query": "false",
            "pause-when-empty-seconds": -1,
            "view-distance": distance,
            "simulation-distance": distance,
        },
    )


class Console:
    def __init__(self, process: subprocess.Popen[str], log: Path):
        self.process = process
        self.log = log
        self.last_command = "startup"
        self.events: SimpleQueue[str | None] = SimpleQueue()
        self.log_error: OSError | None = None

    def log_position(self) -> int:
        return self.log.stat().st_size

    def read_log(self, start: int = 0) -> str:
        with self.log.open(encoding="utf-8") as source:
            source.seek(start)
            return source.read()

    def check_log(self) -> None:
        if self.log_error is not None:
            raise RuntimeError(
                f"Cannot record server output in {self.log}"
            ) from self.log_error

    def record_output(self) -> None:
        assert self.process.stdout is not None
        try:
            with self.log.open("w", encoding="utf-8") as output:
                for line in self.process.stdout:
                    output.write(line)
                    output.flush()
                    self.events.put(line.rstrip())
        except OSError as error:
            self.log_error = error
        finally:
            self.events.put(None)

    def send(self, command: str) -> None:
        if self.process.poll() is not None:
            raise RuntimeError(f"Server exited before {command!r}. See {self.log}")
        self.last_command = command
        assert self.process.stdin is not None
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()

    def expect(self, expression: str, seconds: float = 30) -> re.Match[str]:
        pattern = re.compile(expression)
        deadline = monotonic() + seconds
        while (remaining := deadline - monotonic()) > 0:
            try:
                line = self.events.get(timeout=remaining)
            except Empty:
                break
            if line is None:
                self.check_log()
                raise RuntimeError(
                    f"Server exited after {self.last_command!r}. See {self.log}"
                )
            if match := pattern.search(line):
                return match
        raise TimeoutError(
            f"Timed out waiting for {expression!r} after {self.last_command!r}. See {self.log}"
        )

    def wait_for(self, text: str, seconds: float = 30) -> str:
        return self.expect(re.escape(text), seconds).string

    def command(self, command: str, pattern: str, seconds: float = 30) -> re.Match[str]:
        self.send(command)
        return self.expect(pattern, seconds)


def start_process(
    directory: Path, command: Sequence[str | Path]
) -> subprocess.Popen[str]:
    return subprocess.Popen(
        command,
        cwd=directory,
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        encoding="utf-8",
        errors="replace",
        creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
    )


@contextmanager
def local_server(
    directory: Path,
    command: Sequence[str | Path],
    log_name: str,
    *,
    startup_timeout: float = 120,
    shutdown_timeout: float = 60,
    launch_context: AbstractContextManager[None] | None = None,
) -> Generator[Console]:
    process: subprocess.Popen[str] | None = None
    reader: Thread | None = None
    try:
        with launch_context or nullcontext():
            process = start_process(directory, command)
        console = Console(process, directory / log_name)
        reader = Thread(target=console.record_output, daemon=True)
        reader.start()
        console.wait_for("For help, type", startup_timeout)
        yield console
        console.send("stop")
        try:
            code = process.wait(timeout=shutdown_timeout)
        except subprocess.TimeoutExpired as error:
            raise TimeoutError(
                f"Server did not stop in {shutdown_timeout}s. See {console.log}"
            ) from error
        if code:
            raise RuntimeError(f"Server exited with {code}. See {console.log}")
    finally:
        if process is not None:
            if process.poll() is None:
                process.kill()
                process.wait(timeout=15)
            if reader is not None and reader.ident is not None:
                reader.join(timeout=5)
            assert process.stdin is not None and process.stdout is not None
            process.stdin.close()
            process.stdout.close()
    console.check_log()
