"""Inputs shared by the Takt integration scenarios"""

from collections.abc import Generator
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
import shutil

from tools.server import Console, Fixture, Server, ServerConfig
from tools.server.config import SERVER_JAR, java_executable
from tools.server.mods import installed_mods


@dataclass(frozen=True, slots=True)
class TestSetup:
    fixture: Fixture
    config: ServerConfig
    output: Path
    mods: tuple[tuple[str, Path], ...]
    keep: bool

    @classmethod
    def load(
        cls, source: Path, output: Path, *, with_spark: bool, keep: bool
    ) -> "TestSetup":
        source = source.resolve(strict=True)
        output = output.resolve()
        if not (source / SERVER_JAR).is_file() or not any(
            (source / "libraries").rglob("*.jar")
        ):
            raise ValueError(f"Expected an installed Fabric 26.3 server in {source}")
        if not (source / "eula.txt").is_file():
            raise ValueError(f"Missing eula.txt in {source}")
        installed = installed_mods(source / "mods", () if with_spark else ("spark",))
        required = {"takt", "takt_test", "carpet", "fabric-api"}
        if with_spark:
            required.add("spark")
        if missing := required - installed.keys():
            raise ValueError(f"Missing fixture mods: {', '.join(sorted(missing))}")
        fixture = Fixture(source, ("libraries", "versions", "eula.txt"))
        config = ServerConfig(
            java=java_executable(),
            memory=1536,
            view_distance=3,
            simulation_distance=3,
            jvm=("-Xms256m", "-XX:ActiveProcessorCount=4"),
        )
        return cls(fixture, config, output, tuple(installed.items()), keep)

    @contextmanager
    def scenario(
        self,
        name: str,
        *,
        omit: tuple[str, ...] = ("spark",),
        settings: tuple[str, ...] = (),
    ) -> Generator[Server]:
        with Server(
            self.fixture, self.config, results=self.output / name, keep=self.keep
        ) as instance:
            directory = instance.directory
            mods = directory / "mods"
            mods.mkdir()
            for mod, jar in self.mods:
                if mod not in omit:
                    shutil.copy2(jar, mods)
            instance.properties["white-list"] = "false"
            if settings:
                config = directory / "config"
                config.mkdir()
                (config / "takt.properties").write_text(
                    "\n".join(settings) + "\n", encoding="utf-8"
                )
            yield instance


def start_checked(instance: Server, log: str) -> Console:
    console = instance.start(log)
    if "BLOCK_TRAVERSAL_PARITY_OK" not in console.read_log():
        raise AssertionError(f"Missing traversal probe result in {console.log}")
    return console
