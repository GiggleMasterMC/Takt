"""Local server defaults and Java launch options"""

from collections.abc import Mapping
from dataclasses import dataclass
import os
from pathlib import Path
import shutil
import socket

LOCAL = Path(__file__).resolve().parents[2] / ".local"
SERVER_JAR = Path("versions/26.3/server-26.3.jar")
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


def java_executable() -> Path:
    home = os.environ.get("JAVA_HOME")
    executable = shutil.which(str(Path(home, "bin", "java")) if home else "java")
    if not executable:
        raise FileNotFoundError("Set JAVA_HOME to a JDK 25 installation")
    return Path(executable).resolve()


@dataclass(frozen=True, slots=True)
class ServerConfig:
    java: Path | None = None
    memory: int = 4096
    view_distance: int = 8
    simulation_distance: int = 6
    startup_timeout: float = 120
    shutdown_timeout: float = 60
    jvm: tuple[str, ...] = ()

    def command(self, directory: Path) -> tuple[str | Path, ...]:
        java = self.java or java_executable()
        options = (
            java,
            f"-Xmx{self.memory}M",
            *self.jvm,
            f"-Djava.io.tmpdir={directory / 'tmp'}",
        )
        launcher = directory / "fabric-server-launcher.jar"
        if launcher.is_file():
            return (*options, "-jar", launcher.name, "nogui")
        if (directory / SERVER_JAR).is_file() and (
            directory / "libraries/net/fabricmc/fabric-loader"
        ).is_dir():
            libraries = sorted((directory / "libraries").rglob("*.jar"))
            classpath = os.pathsep.join(
                str(jar.relative_to(directory))
                for jar in [*libraries, directory / SERVER_JAR]
            )
            return (
                *options,
                "-cp",
                classpath,
                "net.fabricmc.loader.impl.launch.knot.KnotServer",
                "nogui",
            )
        if (directory / "server.jar").is_file():
            return (*options, "-jar", "server.jar", "nogui")
        raise FileNotFoundError(f"No Minecraft launcher in {directory}")

    def configure(
        self, directory: Path, settings: Mapping[str, str | int], port: int
    ) -> None:
        write_properties(
            directory / "server.properties",
            {
                "enforce-secure-profile": "false",
                "network-compression-threshold": -1,
                **settings,
                "server-ip": LOOPBACK,
                "server-port": port,
                "online-mode": "false",
                "enable-rcon": "false",
                "enable-query": "false",
                "pause-when-empty-seconds": -1,
                "view-distance": self.view_distance,
                "simulation-distance": self.simulation_distance,
            },
        )
