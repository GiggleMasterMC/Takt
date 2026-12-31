"""Own one writable Minecraft instance across any number of restarts"""

from collections.abc import Sequence
from contextlib import AbstractContextManager, ExitStack, nullcontext
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import mkdtemp
from threading import Thread
from types import TracebackType
from typing import Self

from .config import LOCAL, ServerConfig, local_port
from .console import Console
from .fixture import Fixture
from .mods import Mods
from .player import Player
from .protocol import login


def start_process(
    directory: Path, command: Sequence[str | Path]
) -> subprocess.Popen[str]:
    temp = directory / "tmp"
    temp.mkdir(exist_ok=True)
    environment = {
        **os.environ,
        "TEMP": str(temp),
        "TMP": str(temp),
        "TMPDIR": str(temp),
    }
    return subprocess.Popen(
        command,
        env=environment,
        cwd=directory,
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        encoding="utf-8",
        errors="replace",
        creationflags=subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0,
    )


class Server:
    def __init__(
        self,
        fixture: Fixture,
        config: ServerConfig = ServerConfig(),
        *,
        keep: bool = False,
        results: Path | None = None,
    ):
        self.fixture = fixture
        self.config = config
        self.keep = keep
        self.results = results
        self.properties: dict[str, str | int] = {}
        self._directory: Path | None = None
        self._console: Console | None = None
        self._clients = ExitStack()
        self._reader: Thread | None = None
        self._starts = 0

    @property
    def directory(self) -> Path:
        if self._directory is None:
            raise RuntimeError("Use the server inside a with block")
        return self._directory

    @property
    def mods(self) -> Mods:
        return Mods(self.directory / "mods")

    @property
    def running(self) -> bool:
        return self._console is not None and self._console.process.poll() is None

    @property
    def console(self) -> Console:
        if self._console is None:
            raise RuntimeError("Server has not started")
        return self._console

    def __enter__(self) -> Self:
        if self._directory is not None:
            raise RuntimeError("Server is already in use")
        if self.results and self.results.resolve().is_relative_to(
            self.fixture.root.resolve()
        ):
            raise ValueError("Keep results outside the source fixture")
        runs = LOCAL / "runs"
        runs.mkdir(parents=True, exist_ok=True)
        self._directory = Path(mkdtemp(dir=runs))
        try:
            self.fixture.copy_to(self.directory)
            if self.results:
                self.results.mkdir(parents=True, exist_ok=True)
        except BaseException:
            self._cleanup()
            raise
        return self

    def _cleanup(self) -> None:
        directory = self.directory
        self._directory = None
        if self.keep:
            print(f"Kept test server at {directory}", flush=True)
        else:
            shutil.rmtree(directory)

    def __exit__(
        self,
        kind: type[BaseException] | None,
        error: BaseException | None,
        traceback: TracebackType | None,
    ) -> None:
        try:
            if error is None:
                self.stop()
            else:
                self._close()
        finally:
            self._cleanup()

    def start(
        self,
        log_name: str | None = None,
        *,
        launch_context: AbstractContextManager[None] | None = None,
    ) -> Console:
        if self._console is not None:
            raise RuntimeError("Stop the current session before starting another")
        self.config.configure(self.directory, self.properties, local_port())
        command = self.config.command(self.directory)
        self._starts += 1
        log = (self.results or self.directory) / (
            log_name or f"console-{self._starts}.log"
        )
        try:
            with launch_context or nullcontext():
                process = start_process(self.directory, command)
                self._console = Console(process, log)
            console = self.console
            self._reader = Thread(target=console.record_output, daemon=True)
            self._reader.start()
            # A cold template conversion can outlast the normal startup timeout
            while True:
                status = console.expect(
                    r"(?P<ready>For help, type)|Checked \d+/\d+ pack templates, converted \d+",
                    self.config.startup_timeout,
                )
                if status["ready"]:
                    break
            return console
        except BaseException:
            self._close()
            raise

    def _close(self) -> None:
        if self._console is None:
            return
        process = self._console.process
        self._console = None
        reader, self._reader = self._reader, None
        try:
            self._clients.close()
        finally:
            with process:
                if process.poll() is None:
                    process.kill()
                    process.wait(timeout=15)
                if reader and reader.ident is not None:
                    reader.join(timeout=5)

    def stop(self) -> None:
        if self._console is None:
            return
        console = self.console
        try:
            console.send("stop")
            timeout = self.config.shutdown_timeout
            try:
                code = console.process.wait(timeout=timeout)
            except subprocess.TimeoutExpired as error:
                raise TimeoutError(
                    f"Server did not stop in {timeout}s. See {console.log}"
                ) from error
            if code:
                raise RuntimeError(f"Server exited with {code}. See {console.log}")
        finally:
            self._close()
        console.check_log()

    def restart(self) -> Console:
        self.stop()
        return self.start()

    def command(self, command: str) -> None:
        self.console.send(command)

    def spawn_player(self, name: str) -> Player:
        player = Player(name, self.console)
        player.spawn()
        return player

    def save(self, *, flush: bool = False) -> None:
        self.console.query("save-all flush" if flush else "save-all", "Saved the game")

    def connect(self, name: str) -> Player:
        console = self.console
        self._clients.enter_context(login(self.directory, name))
        console.wait_for(f"{name} joined the game")
        return Player(name, console)
