"""Line-oriented server console with a log for multi-line checks"""

import re
import subprocess
from pathlib import Path
from queue import Empty, SimpleQueue
from time import perf_counter


class Console:
    def __init__(self, process: subprocess.Popen[str], log: Path):
        self.process = process
        self.log = log
        self.last_command = "startup"
        self.events: SimpleQueue[tuple[float, str] | None] = SimpleQueue()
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
            with open(self.log, "w", encoding="utf-8") as output:
                for line in self.process.stdout:
                    received = perf_counter()
                    output.write(line)
                    output.flush()
                    self.events.put((received, line.rstrip()))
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

    def expect(
        self, expression: str, seconds: float = 30, *, since: float = 0
    ) -> re.Match[str]:
        pattern = re.compile(expression)
        deadline = perf_counter() + seconds
        while (remaining := deadline - perf_counter()) > 0:
            try:
                event = self.events.get(timeout=remaining)
            except Empty:
                break
            if event is None:
                self.check_log()
                raise RuntimeError(
                    f"Server exited after {self.last_command!r}. See {self.log}"
                )
            received, line = event
            if received < since:
                continue
            if match := pattern.search(line):
                return match
        raise TimeoutError(
            f"Timed out waiting for {expression!r} after {self.last_command!r}. See {self.log}"
        )

    def wait_for(self, text: str, seconds: float = 30) -> str:
        return self.expect(re.escape(text), seconds).string

    def query(self, command: str, pattern: str, seconds: float = 30) -> re.Match[str]:
        since = perf_counter()
        self.send(command)
        return self.expect(pattern, seconds, since=since)
