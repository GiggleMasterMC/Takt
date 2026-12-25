"""Run one local server and stream its console to a log and a command queue"""

import os
import re
import subprocess
from collections.abc import Generator, Sequence
from contextlib import AbstractContextManager, contextmanager, nullcontext
from pathlib import Path
from queue import Empty, SimpleQueue
from threading import Thread
from time import monotonic


class Console:
    def __init__(self, process: subprocess.Popen[str], log: Path):
        self.process = process
        self.log = log
        self.last_command = "startup"
        self.events: SimpleQueue[str | Exception | None] = SimpleQueue()

    def read_logs(self) -> None:
        assert self.process.stdout is not None
        try:
            with self.log.open("w", encoding="utf-8") as output:
                for line in self.process.stdout:
                    output.write(line)
                    output.flush()
                    self.events.put(line.rstrip())
        except OSError as error:
            self.events.put(error)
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
                raise RuntimeError(
                    f"Server exited after {self.last_command!r}. See {self.log}"
                )
            if isinstance(line, Exception):
                raise RuntimeError(
                    f"Cannot read server output for {self.log}"
                ) from line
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


@contextmanager
def local_server(
    directory: Path,
    command: Sequence[str | Path],
    log_name: str,
    *,
    startup_timeout: float = 120,
    launch_context: AbstractContextManager[None] | None = None,
) -> Generator[Console]:
    process: subprocess.Popen[str] | None = None
    reader: Thread | None = None
    try:
        with launch_context or nullcontext():
            process = subprocess.Popen(
                command,
                cwd=directory,
                stdin=subprocess.PIPE,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                encoding="utf-8",
                errors="replace",
                creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
            )
        console = Console(process, directory / log_name)
        reader = Thread(target=console.read_logs, daemon=True)
        reader.start()
        console.wait_for("For help, type", startup_timeout)
        yield console
        console.send("stop")
        if code := process.wait(timeout=60):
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
