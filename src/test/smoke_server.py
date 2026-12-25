"""One disposable server per scenario. Restarts reuse only that scenario's world"""

import os
import shutil
import socket
import sys
import tempfile
from collections.abc import Generator
from contextlib import contextmanager
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
from fabric_mods import installed_mods
from local_server import Console, local_server


def prepare(
    source: Path,
    name: str,
    *,
    omit: tuple[str, ...] = (),
    settings: tuple[str, ...] = (),
    login: bool = False,
) -> Path:
    installed = installed_mods(source / "mods", omit)
    required = {"takt", "takt_test", "carpet", "fabric-api"} - set(omit)
    if missing := required - installed.keys():
        raise ValueError(f"Missing fixture mods: {', '.join(sorted(missing))}")

    root = Path(__file__).resolve().parents[2] / "build" / "smoke"
    root.mkdir(parents=True, exist_ok=True)
    directory = Path(tempfile.mkdtemp(prefix=f"{name}-", dir=root))
    print(f"{name}: {directory}", flush=True)

    shutil.copy2(source / "eula.txt", directory)
    for item in ("libraries", "versions"):
        shutil.copytree(source / item, directory / item)

    mods = directory / "mods"
    mods.mkdir()
    for jar in installed.values():
        shutil.copy2(jar, mods)

    port = 0
    if login:
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            port = probe.getsockname()[1]
    properties: dict[str, str | int] = {
        "server-ip": "127.0.0.1",
        "server-port": port,
        "online-mode": "false",
        "white-list": "false",
        "enforce-secure-profile": "false",
        "network-compression-threshold": -1,
        "pause-when-empty-seconds": -1,
        "view-distance": 3,
        "simulation-distance": 3,
    }
    (directory / "server.properties").write_text(
        "".join(f"{key}={value}\n" for key, value in properties.items()),
        encoding="utf-8",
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
    server = directory / "versions/26.3/server-26.3.jar"
    if not server.is_file() or not libraries:
        raise ValueError(f"Expected an installed Fabric 26.3 server in {directory}")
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
        if "BLOCK_TRAVERSAL_PARITY_OK" not in console.log.read_text(encoding="utf-8"):
            raise AssertionError(f"Missing traversal probe result in {console.log}")
        yield console
