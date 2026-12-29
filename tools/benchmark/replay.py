"""Check behavior on fresh worlds without loading trace hooks in timed JVMs"""

from dataclasses import dataclass, replace
import json
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
from typing import cast

from tools.analysis.parity import EXPECTED, compare_replay
from tools.benchmark.inputs import FrozenInputs, digest, verify_activation, write_json
from tools.benchmark.platform import configure_mods
from tools.benchmark.probes import check_probes
from tools.benchmark.schedule import Comparison
from tools.matrix import Matrix, ModSet
from tools.server import Fixture, Server, ServerConfig
from tools.server.config import LOCAL
from tools.takt import RuntimeState

BOXES = LOCAL / "experiments/donjon/donjon-boxes.csv"
SEED = 321
PLAYER_REPLAYS = {"inventory", "tracking", "save-phase", "tnt-carpet"}
CSV = {
    "cold-access": ("taktbench-cold-access.csv", 18),
    "donjon": ("taktbench-donjon.csv", 1),
    "save-phase": ("taktbench-save-phases.csv", 4),
    "tracking": ("taktbench-tracking.csv", 322),
}


@dataclass(frozen=True, slots=True)
class Job:
    name: str
    mods: ModSet

    @property
    def path(self) -> Path:
        return Path(self.mods.environment.name) / self.name


def plan(scenario: str, matrix: Matrix, choices: tuple[ModSet, ...]) -> list[Job]:
    names = tuple(EXPECTED) if scenario == "all" else (scenario,)
    if PLAYER_REPLAYS.intersection(names) and any(
        "carpet" not in mods.required for mods in choices
    ):
        raise ValueError("Player replays require Carpet")
    if "donjon" in names and not BOXES.is_file():
        raise FileNotFoundError(f"Missing Donjon piece boxes: {BOXES}")
    for probe in {dict(mods.jars)["takt_benchmark_probe"] for mods in choices}:
        check_probes(probe, replays=names)
    jobs: list[Job] = []
    for name in names:
        for mods in choices:
            if name == "tracking" and "vmp" not in mods.required:
                if len(choices) > 1:
                    continue
                mods = matrix.resolve(
                    replace(
                        mods.environment, mods=mods.environment.mods.with_mods("vmp")
                    ),
                    probe=dict(mods.jars)["takt_benchmark_probe"],
                )
            jobs.append(Job(name, mods))
    return jobs


def start(server: Server) -> None:
    server.properties.update(
        {
            "level-seed": SEED,
            "level-type": "minecraft:flat",
            "generator-settings": json.dumps(
                {
                    "biome": "minecraft:plains",
                    "layers": [
                        {"block": "minecraft:bedrock", "height": 1},
                        {"block": "minecraft:dirt", "height": 2},
                        {"block": "minecraft:grass_block", "height": 1},
                    ],
                }
            ),
        }
    )
    configure_mods(server.directory)
    server.start()


def capture(server: Server, name: str, target: Path) -> None:
    console = server.console
    console.send("gamerule spawn_mobs false")
    console.send("gamerule block_drops true")
    if name in PLAYER_REPLAYS:
        server.spawn_player("SavePlain")
        if name == "tracking":
            console.send("gamemode creative SavePlain")
            console.query("tp SavePlain 0 160 0", "Teleported SavePlain")
    outcome = console.query("taktbench replay", r"TAKT_REPLAY_(DONE|FAILED)", 100)
    if outcome[1] != "DONE":
        raise RuntimeError(f"{name} failed, see {console.log}")
    server.stop()
    files: list[str] = []
    if name in CSV:
        files.append(CSV[name][0])
    if name == "tnt":
        files.extend(("taktbench-hits.bin", "taktbench-pushes.bin"))
    files.append("taktbench-replay.json")
    for file in files:
        shutil.copy2(server.directory / file, target)


def pair(
    name: str,
    root: Path,
    fixture: Path,
    java: Path,
    inputs: FrozenInputs,
    feature: str | None,
    keep: bool,
    boxes: Path | None = None,
) -> None:
    config = ServerConfig(
        java=java,
        memory=4096,
        view_distance=3,
        simulation_distance=3,
        jvm=("-XX:ActiveProcessorCount=4", f"-Dtaktbench.probes={name}"),
        startup_timeout=180,
    )
    files = (
        "libraries",
        "versions",
        "server.jar",
        "fabric-server-launcher.jar",
        "config",
        "defaultconfigs",
    )
    source = Fixture(
        fixture, ("eula.txt", *(f for f in files if (fixture / f).exists()))
    )
    previous: dict[str, RuntimeState] = {}
    for variant in inputs.variants:
        target = root / variant.name
        print(f"Checking {target}", flush=True)
        with Server(source, config, results=target, keep=keep) as server:
            inputs.install(server.directory, variant)
            if name == "donjon":
                assert boxes is not None
                shutil.copy2(boxes, server.directory)
            start(server)
            state = RuntimeState.capture(server, variant)
            write_json(target / "runtime.json", state.as_dict())
            verify_activation(state, variant, inputs, previous, feature)
            capture(server, name, target)
    a, b = inputs.variants
    print(name, compare_replay(name, root / a.name, root / b.name), flush=True)


def run(
    jobs: list[Job],
    fixture: Path,
    java: Path,
    comparison: Comparison,
    output: Path,
    feature: str | None,
    keep: bool,
) -> None:
    variants = comparison.resolve()
    if output.is_relative_to(fixture) or fixture.is_relative_to(output):
        raise ValueError("The results and fixture must be separate directories")
    output.mkdir(parents=True, exist_ok=False)
    with TemporaryDirectory(dir=LOCAL, prefix="inputs-") as tmp:
        frozen: dict[ModSet, FrozenInputs] = {}
        boxes = None
        if any(job.name == "donjon" for job in jobs):
            boxes = Path(shutil.copy2(BOXES, Path(tmp)))
        for job in jobs:
            if job.mods not in frozen:
                folder = Path(tmp) / str(len(frozen))
                folder.mkdir()
                frozen[job.mods] = FrozenInputs.freeze(folder, variants, job.mods)
        write_json(
            output / "replays.json",
            {
                "seed": SEED,
                "feature": feature,
                "boxes": digest(boxes) if boxes else None,
                "jobs": {
                    job.path.as_posix(): {
                        "builds": frozen[job.mods].builds(),
                        "configs": frozen[job.mods].configs(),
                        "inputs": frozen[job.mods].hashes,
                    }
                    for job in jobs
                },
            },
        )
        for job in jobs:
            pair(
                job.name,
                output / job.path,
                fixture,
                java,
                frozen[job.mods],
                feature,
                keep,
                boxes,
            )


def report(root: Path) -> None:
    manifest: object = json.loads((root / "replays.json").read_text(encoding="utf-8"))
    if not isinstance(manifest, dict):
        raise ValueError("Invalid replay manifest")
    jobs = cast(dict[str, object], manifest).get("jobs")
    if not isinstance(jobs, dict) or not jobs:
        raise ValueError("Missing replay jobs")
    for path in cast(dict[str, object], jobs):
        env, _, name = path.partition("/")
        if (
            env not in ("pack", "minimal", "neither", "lithium", "vmp", "lithium-vmp")
            or name not in EXPECTED
        ):
            raise ValueError(f"Unknown replay: {path}")
        if name in CSV:
            for variant in ("A", "B"):
                filename, rows = CSV[name]
                trace = root / path / variant / filename
                if len(trace.read_text(encoding="utf-8").splitlines()) != rows + 1:
                    raise ValueError(f"Expected {rows} diagnostic rows in {trace}")
        print(path, compare_replay(name, root / path / "A", root / path / "B"))
