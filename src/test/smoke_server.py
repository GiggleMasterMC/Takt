"""One disposable server per scenario. Restarts reuse only that scenario's world"""

import os
import shutil
import sys
import tempfile
from collections.abc import Generator
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
from fabric_mods import installed_mods
from local_server import LOOPBACK as LOOPBACK
from local_server import Console, configure_server, local_port, local_server


SERVER_JAR = Path("versions/26.3/server-26.3.jar")
DEFAULT_OUTPUT = Path(__file__).resolve().parents[2] / "build/smoke"


@dataclass(frozen=True)
class SmokeFixture:
    source: Path
    output: Path
    mods: tuple[tuple[str, Path], ...]

    @classmethod
    def load(cls, source: Path, output: Path, *, with_spark: bool) -> "SmokeFixture":
        source = source.resolve(strict=True)
        output = output.resolve()
        if output.is_relative_to(source):
            raise ValueError("Keep smoke test output outside the source server")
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
        output.mkdir(parents=True, exist_ok=True)
        return cls(source, output, tuple(installed.items()))

    def prepare(
        self,
        name: str,
        *,
        omit: tuple[str, ...] = ("spark",),
        settings: tuple[str, ...] = (),
        login: bool = False,
    ) -> Path:
        directory = Path(tempfile.mkdtemp(prefix=f"{name}-", dir=self.output))
        print(f"{name}: {directory}", flush=True)
        shutil.copy2(self.source / "eula.txt", directory)
        for item in ("libraries", "versions"):
            shutil.copytree(self.source / item, directory / item)

        mods = directory / "mods"
        mods.mkdir()
        for mod, jar in self.mods:
            if mod not in omit:
                shutil.copy2(jar, mods)

        configure_server(
            directory,
            {
                "white-list": "false",
                "enforce-secure-profile": "false",
                "network-compression-threshold": -1,
            },
            port=local_port() if login else 0,
            distance=3,
        )
        if settings:
            config = directory / "config"
            config.mkdir()
            (config / "takt.properties").write_text(
                "\n".join(settings) + "\n", encoding="utf-8"
            )
        return directory


@contextmanager
def smoke_server(directory: Path, log_name: str) -> Generator[Console]:
    java = (
        Path(os.environ["JAVA_HOME"], "bin", "java")
        if "JAVA_HOME" in os.environ
        else "java"
    )
    libraries = sorted((directory / "libraries").rglob("*.jar"))
    server = directory / SERVER_JAR
    classpath = os.pathsep.join(str(jar) for jar in [*libraries, server])
    with local_server(
        directory,
        [
            java,
            "-Xms256m",
            "-Xmx1536m",
            "-XX:ActiveProcessorCount=4",
            "-cp",
            classpath,
            "net.fabricmc.loader.impl.launch.knot.KnotServer",
            "nogui",
        ],
        log_name,
    ) as console:
        if "BLOCK_TRAVERSAL_PARITY_OK" not in console.read_log():
            raise AssertionError(f"Missing traversal probe result in {console.log}")
        yield console
