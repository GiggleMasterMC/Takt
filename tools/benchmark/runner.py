"""Run one pair of variants in one selected mod environment"""

from dataclasses import dataclass, replace
from pathlib import Path
import re
import shutil
import subprocess
from tempfile import TemporaryDirectory
from time import monotonic, monotonic_ns, sleep

from tools.analysis import report as results
from tools.analysis.parity import interrupted_bursts
from tools.benchmark.metrics import Metric, Role, Source, describe
from tools.benchmark import replay
from tools.benchmark.inputs import (
    FrozenInputs,
    digest,
    world_digest,
    write_json,
    verify_activation,
)
from tools.benchmark.platform import configure_mods, pinned_process
from tools.benchmark.schedule import Comparison, WARMUP_TICKS, MEASUREMENT_TICKS, orders
from tools.benchmark.probes import check_probes
from tools.benchmark.scenario import Snapshot
from tools.benchmark.scenarios import tnt
from tools.benchmark.scenarios.stress import (
    BRIDGE_PLAYER,
    catalog,
    requires_sprint,
    scenario_names,
    validate_mode,
    create_stress_pack,
    has_bridge,
    wanted_counts,
    stress_metrics,
    validate_stress_counts,
)
from tools.benchmark.scenarios.workload import PLAYERS, STATS, create_pack
from tools.environment import Environment
from tools.fixtures.players import check_players
from tools.matrix import Matrix, local_path
from tools.server import Console, Fixture, Server, ServerConfig
from tools.server.config import LOCAL
from tools.server.mods import installed_mods
from tools.takt import RuntimeState

WORLD = "benchmark-world"
CPU_COUNT = 3
JVM = ("-Xms2G", "-XX:ActiveProcessorCount=3", "-Dfile.encoding=UTF-8")
PACK_DIRS = ("libraries", "versions", ".fabric", "mods", "config", "defaultconfigs")
PACK_FILES = (
    "server.properties",
    "eula.txt",
    "server.jar",
    "fabric-server-launcher.jar",
)


@dataclass(frozen=True, slots=True, kw_only=True)
class Launch:
    java: Path
    cpus: tuple[int, ...]
    fixture: Path
    scenario: str | None = None
    movement_queue: bool = False

    @property
    def probes(self) -> tuple[str, ...]:
        selected: tuple[str, ...] = ()
        if self.scenario == "tnt":
            selected = ("explosion-seed",)
        elif self.scenario and (definition := catalog().get(self.scenario)):
            selected = definition.probes
        return selected + (("movement-queue",) if self.movement_queue else ())


@dataclass(frozen=True, slots=True, kw_only=True)
class Preparation(Launch):
    source: Path
    datapacks: Path | None = None


@dataclass(frozen=True, slots=True, kw_only=True)
class Benchmark(Launch):
    comparison: Comparison
    output: Path
    environment: Environment
    probe: Path | None
    sprint: bool
    workload: str = "stress"
    spark: bool = False
    jfr: bool = False
    keep_server: bool = False
    dimension: str = "minecraft:the_nether"
    center: tuple[int, int] = (4096, 4096)
    radius: int = 192
    feature: str | None = None

    def validate(self) -> None:
        if self.workload not in ("stress", "mixed", "worldgen"):
            raise ValueError("Unknown workload")
        if self.workload == "worldgen":
            if self.probe or self.sprint or self.movement_queue:
                raise ValueError(
                    "Chunky measures completion separately from tick comparisons"
                )
            if self.radius <= 0 or not re.fullmatch(
                r"[a-z0-9_.-]+:[a-z0-9_./-]+", self.dimension
            ):
                raise ValueError("Expected a dimension ID and positive radius")
        elif not self.probe:
            raise ValueError("A tick comparison needs the benchmark probe")
        if self.workload == "stress" and self.scenario not in scenario_names():
            raise ValueError(f"Unknown stress scenario {self.scenario}")
        if self.scenario and self.workload != "stress":
            raise ValueError("Only stress runs use scenarios")
        if self.scenario:
            validate_mode(self.scenario, self.sprint)
        if self.output.resolve().is_relative_to(
            self.fixture.resolve()
        ) or self.fixture.resolve().is_relative_to(self.output.resolve()):
            raise ValueError("The results and fixture must be separate directories")
        if self.probe:
            check_probes(
                self.probe, self.probes, ("tnt",) if self.scenario == "tnt" else ()
            )
        local_path(self.output)


def benchmark_config(args: Launch) -> ServerConfig:
    options: list[str] = list(JVM)
    if args.probes:
        options.append(f"-Dtaktbench.probes={','.join(args.probes)}")
    if "movement-queue" in args.probes:
        options.append("--add-opens=java.base/java.util=ALL-UNNAMED")
    return ServerConfig(
        java=args.java,
        memory=8192,
        view_distance=4,
        simulation_distance=4,
        jvm=tuple(options),
        startup_timeout=180,
    )


def start_benchmark(args: Launch, instance: Server) -> Console:
    instance.properties.update({"level-name": WORLD, "motd": "Takt Benchmark"})
    configure_mods(instance.directory)
    return instance.start("bench-console.log", launch_context=pinned_process(args.cpus))


def pack_fixture(root: Path, *extra: str) -> Fixture:
    files = tuple(name for name in (*PACK_FILES, *PACK_DIRS) if (root / name).exists())
    return Fixture(root, (*files, *extra))


def prepare(args: Preparation) -> None:
    source = args.source.resolve()
    fixture = args.fixture.resolve()
    if fixture.is_relative_to(source) or source.is_relative_to(fixture):
        raise ValueError(
            "The source pack and prepared fixture must be separate directories"
        )
    if fixture.exists():
        raise FileExistsError(fixture)
    if not (source / "eula.txt").is_file() or not (source / "mods").is_dir():
        raise ValueError(f"Expected a Fabric server with eula.txt and mods in {source}")
    original = pack_fixture(source)
    with Server(
        original, benchmark_config(args), results=LOCAL / "results/prepare"
    ) as instance:
        prepare_world(args, instance)
        fixture.mkdir(parents=True)
        try:
            pack_fixture(instance.directory, WORLD, "takt-bench-fixture.json").copy_to(
                fixture
            )
        except BaseException:
            shutil.rmtree(fixture)
            raise
    print(f"Prepared {fixture}", flush=True)


def prepare_world(args: Preparation, instance: Server) -> None:
    fixture = instance.directory
    installed = installed_mods(fixture / "mods")
    for mod, jar in installed.items():
        if mod in {
            "takt",
            "takt_test",
            "takt_benchmark_probe",
        }:
            (fixture / "mods" / jar.name).unlink()
    if args.datapacks:
        shutil.copytree(args.datapacks, fixture / WORLD / "datapacks")
    create_pack(fixture / WORLD)

    console = start_benchmark(args, instance)
    console.send("execute in minecraft:overworld run function takt_bench:load_sites")
    # A forced region ticket starts generation. Wait for the outer chunk corners before building
    wait_for_sites(console, "takt_bench", "TAKT_SITES_LOADED")
    console.query(
        "execute in minecraft:overworld run function takt_bench:build",
        r"TAKT_SITES_BUILT",
    )
    console.send("function takt_bench:objectives")
    console.send("execute in minecraft:overworld run forceload remove all")
    console.query("save-all flush", r"Saved the game", 90)

    instance.stop()
    # Record the pack and a digest over the sealed world so every run can prove where it started
    write_json(
        fixture / "takt-bench-fixture.json",
        {
            "worldSha256": world_digest(fixture / WORLD),
            "mods": {
                jar.name: digest(jar)
                for jar in sorted((fixture / "mods").glob("*.jar"))
            },
        },
    )


def wait_for_sites(console: Console, namespace: str, message: str) -> None:
    deadline = monotonic() + 180
    while monotonic() < deadline:
        try:
            console.query(
                f"execute in minecraft:overworld run function {namespace}:loaded",
                message,
                5,
            )
        except TimeoutError:
            continue
        return
    raise TimeoutError(f"Benchmark regions failed to load. See {console.log}")


def spawn_workload(console: Console) -> None:
    console.send("execute in minecraft:overworld run function takt_bench:spawn")
    check_players(console, PLAYERS)
    console.send("execute in minecraft:overworld run function takt_bench:start")


def read_counts(console: Console, namespace: str, storage: str) -> dict[str, int]:
    console.send(f"execute in minecraft:overworld run function {namespace}:counts")
    response = console.query(
        f"data get storage {namespace}:{storage} counts",
        r"following contents: (\{.*\})",
    )
    return {
        key: int(count) for key, count in re.findall(r"(\w+):\s*(-?\d+)", response[1])
    }


def work_counts(console: Console) -> dict[str, int]:
    counts = read_counts(console, "takt_bench", "workload")
    return {
        f"{name}_{label}": counts.get(f"{name}_{label}", 0)
        for (name, _), label in STATS.items()
    }


def stress_counts(console: Console) -> dict[str, int]:
    return read_counts(console, "takt_stress", "work")


def spawn_stress(
    console: Console, scenario: str, *, freeze_flow: bool = False
) -> dict[str, int]:
    console.send("execute in minecraft:overworld run function takt_stress:load")
    wait_for_sites(console, "takt_stress", "TAKT_STRESS_LOADED")
    console.query(
        "execute in minecraft:overworld run function takt_stress:build",
        r"TAKT_STRESS_BUILT",
    )
    if freeze_flow:
        # A sprint restores the frozen state. Console and profiler delays cannot advance the flow.
        console.send("tick freeze")
    console.query(
        "execute in minecraft:overworld run function takt_stress:spawn",
        r"TAKT_STRESS_SPAWNED",
        60,
    )
    if scenario == "moving-drops":
        console.send(
            "execute in minecraft:overworld run function takt_stress:flow/start"
        )
    if has_bridge(scenario):
        console.query(
            "execute in minecraft:overworld run function takt_stress:bridge/player",
            rf"\b{BRIDGE_PLAYER.name} joined the game",
            60,
        )
        console.query(
            "execute in minecraft:overworld run function takt_stress:bridge/start",
            r"TAKT_STRESS_BRIDGE_STARTED",
        )
    if definition := catalog().get(scenario):
        case = definition()
        case.start(console)
        initial = stress_counts(console)
        case.validate(Snapshot(0, initial))
        return initial
    initial = stress_counts(console)
    expected = wanted_counts(scenario)
    if any(initial.get(key) != count for key, count in expected.items()):
        raise AssertionError(
            f"Stress setup expected {expected}, got {initial}. See {console.log}"
        )
    return initial


def probe_ticks(console: Console, ticks: int, sprint: bool) -> int:
    mode = "sprint" if sprint else "start"
    console.query(f"taktbench {mode} {ticks}", r"TAKT_BENCH_STARTED", 15)
    outcome = console.expect(
        r"TAKT_BENCH_(DONE|FAILED)(?: ticks=\d+ explosions=(\d+))?",
        max(60, ticks / 8 + 30),
    )
    if outcome[1] != "DONE":
        raise RuntimeError(f"The tick probe failed, see {console.log}")
    if sprint:
        console.wait_for("Sprint completed", 30)
    return int(outcome[2] or 0)


def measure_bursts(console: Console, directory: Path) -> dict[str, int]:
    totals: dict[str, int] = {}
    console.send("schedule clear takt_stress:wave")
    console.send("gamerule block_drops false")
    tnt.copy_sample(directory, "taktbench", "waves")
    for label in tnt.BURSTS:
        console.send(tnt.NETHER + "kill @e[tag=tb_victim]")
        console.send(tnt.NETHER + "kill @e[type=item,x=648,y=208,z=8,distance=..16]")
        probe_ticks(console, 25, True)
        tnt.arm_burst(console)
        explosions = probe_ticks(console, 1, True)
        tnt.validate_burst(label, explosions)
        totals[label] = explosions
        tnt.copy_sample(directory, "taktbench", label)
    tnt.copy_sample(directory, "waves", "taktbench")
    return totals


def jfr(java: Path, directory: Path, pid: int, *arguments: str) -> None:
    command = (java.with_name(f"jcmd{java.suffix}"), str(pid), *arguments)
    result = subprocess.run(
        command, cwd=directory, check=True, capture_output=True, text=True, timeout=30
    )
    print(result.stdout.strip(), flush=True)


def start_profiles(args: Benchmark, directory: Path, console: Console) -> None:
    if args.spark:
        console.query(
            "spark profiler start --thread * --interval 10 --save-to-file",
            r"Profiler is now running",
            30,
        )
    if args.jfr:
        jfr(
            args.java,
            directory,
            console.process.pid,
            "JFR.start",
            "name=taktbench",
            "settings=profile",
        )


def stop_profiles(args: Benchmark, directory: Path, console: Console) -> None:
    if args.jfr:
        jfr(
            args.java,
            directory,
            console.process.pid,
            "JFR.stop",
            "name=taktbench",
            "filename=taktbench.jfr",
        )
    if args.spark:
        console.query(
            "spark profiler stop --save-to-file",
            r"Data has been written to: .+\.sparkprofile",
            45,
        )


def execute_workload(args: Benchmark, directory: Path, console: Console) -> None:
    initial: dict[str, int] | None = None
    freeze_flow = (
        args.scenario == "moving-drops" or requires_sprint(args.scenario)
    ) and args.sprint
    if args.scenario:
        initial = spawn_stress(console, args.scenario, freeze_flow=freeze_flow)
        sample = stress_counts
    else:
        spawn_workload(console)
        sample = work_counts
    warm_blasts = probe_ticks(console, WARMUP_TICKS, args.sprint)
    if "movement-queue" in args.probes:
        (directory / "taktbench-ticks.csv").rename(
            directory / "taktbench-warmup-ticks.csv"
        )
    start_profiles(args, directory, console)
    before = sample(console)
    definition = catalog().get(args.scenario) if args.scenario else None
    case = definition() if definition else None
    if case is not None:
        case.validate(Snapshot(WARMUP_TICKS, before, warm_blasts))
    blasts = probe_ticks(console, MEASUREMENT_TICKS, args.sprint)
    after = sample(console)
    if case is not None:
        case.validate(Snapshot(WARMUP_TICKS + MEASUREMENT_TICKS, after, blasts))
    if before.keys() != after.keys():
        raise AssertionError(
            f"Work counters changed from {before} to {after}. See {console.log}"
        )
    counts = {key: after[key] - before[key] for key in before}
    observations = {"before": before, "after": after, "delta": counts}
    if initial is not None:
        observations["initial"] = initial
    stop_profiles(args, directory, console)
    if args.scenario and initial is not None and case is None:
        validate_stress_counts(
            args.scenario,
            initial,
            before,
            after,
            MEASUREMENT_TICKS,
            WARMUP_TICKS,
            args.sprint,
        )
    if args.scenario == "tnt":
        # Reject a failed wave before arming either large burst
        interrupted_bursts(console.log, MEASUREMENT_TICKS, tnt.BURSTS)
        tnt.validate_waves(before, WARMUP_TICKS, warm_blasts)
        tnt.validate_waves(counts, MEASUREMENT_TICKS, blasts)
        observations["explosions"] = {
            "warmup": warm_blasts,
            "measurement": blasts,
            **measure_bursts(console, directory),
        }
    write_json(directory / "taktbench-workload.json", observations)
    if initial is not None:
        print(f"{directory.name}: stress counts {before} -> {after}", flush=True)
    else:
        print(f"{directory.name}: {counts}", flush=True)


def measure_worldgen(args: Benchmark, directory: Path, console: Console) -> None:
    # Each worker gets the same copied world and a target far from the mixed workload
    x, z = args.center
    console.query(f"chunky world {args.dimension}", r"World changed")
    console.query("chunky shape circle", r"Shape changed")
    console.query(f"chunky center {x} {z}", r"Center changed")
    console.query(f"chunky radius {args.radius}", r"Radius changed")
    sleep(WARMUP_TICKS / 20)
    start_profiles(args, directory, console)
    start = monotonic_ns()
    console.query("chunky start", r"Task started", 20)
    event = console.expect(
        rf"Task finished for {re.escape(args.dimension)}\. Processed: ([\d,._ ]+) chunks",
        900,
    )
    elapsed = monotonic_ns() - start
    chunks = int(re.sub(r"\D", "", event[1]))
    stop_profiles(args, directory, console)
    write_json(
        directory / "taktbench-worldgen.json",
        {
            "dimension": args.dimension,
            "center": args.center,
            "radius": args.radius,
            "processedChunks": chunks,
            "wallNanos": elapsed,
        },
    )
    print(
        f"{directory.name}: Chunky processed {chunks} chunks in {elapsed / 1e9:.2f} s",
        flush=True,
    )


def collect_results(directory: Path, target: Path) -> None:
    for pattern in (
        "taktbench-*.json",
        "taktbench-*.csv",
        "taktbench.jfr",
        "*.sparkprofile",
    ):
        for path in directory.glob(pattern):
            shutil.copy2(path, target)
    for label in tnt.BURSTS:
        for suffix in ("metrics.json", "ticks.csv"):
            path = directory / f"{label}-{suffix}"
            if path.exists():
                shutil.copy2(path, target)
    for path in (directory / "config/spark").rglob("*.sparkprofile"):
        shutil.copy2(path, target)


def verify_fixture(fixture: Path) -> dict[str, object]:
    metadata = results.read_json(fixture / "takt-bench-fixture.json")
    if world_digest(fixture / WORLD) != metadata.get("worldSha256"):
        raise ValueError(f"Benchmark fixture world changed: {fixture / WORLD}")
    if {
        jar.name: digest(jar) for jar in sorted((fixture / "mods").glob("*.jar"))
    } != metadata.get("mods"):
        raise ValueError(f"Benchmark fixture modpack changed: {fixture / 'mods'}")
    return metadata


def run(args: Benchmark, *additional: Benchmark) -> None:
    jobs = (args, *additional)
    for job in jobs:
        job.validate()
        if job != replace(args, output=job.output, environment=job.environment):
            raise ValueError(
                "Only the mod environment and output can vary within a matrix"
            )
        if job.output.exists():
            raise FileExistsError(f"Result already exists: {job.output}")

    matrix = Matrix.load(args.fixture)
    metadata = verify_fixture(matrix.fixture)
    variants = args.comparison.resolve()
    LOCAL.mkdir(exist_ok=True)
    with TemporaryDirectory(dir=LOCAL, prefix="inputs-") as tmp:
        frozen: list[FrozenInputs] = []
        for index, job in enumerate(jobs):
            selected = matrix.resolve(job.environment, probe=job.probe)
            target = Path(tmp) / str(index)
            target.mkdir()
            frozen.append(FrozenInputs.freeze(target, variants, selected))
        stress_pack = Path(tmp) / "takt_stress"
        if args.scenario:
            create_stress_pack(stress_pack, args.scenario)
        for job, inputs in zip(jobs, frozen, strict=True):
            run_environment(job, matrix, metadata, inputs, stress_pack)


def run_environment(
    args: Benchmark,
    matrix: Matrix,
    metadata: dict[str, object],
    inputs: FrozenInputs,
    stress_pack: Path,
) -> None:
    config = benchmark_config(args)
    output = args.output.resolve()
    output.mkdir(parents=True)
    baseline, candidate = inputs.variants
    metrics: tuple[Metric, ...]
    if args.scenario:
        metrics = stress_metrics(args.scenario)
    elif args.workload == "mixed":
        metrics = tuple(
            Metric(f"{name}_{label}", "actions", Role.WORK, Source.DELTA)
            for (name, _), label in STATS.items()
        )
    else:
        metrics = results.WORLDGEN_METRICS
    manifest: dict[str, object] = {
        "fixture": metadata,
        "metrics": describe(metrics),
        "performanceColumns": list(
            results.WORLDGEN_COLUMNS
            if args.workload == "worldgen"
            else results.MIXED_COLUMNS
        ),
        "environment": args.environment.name,
        "workload": args.workload,
        "cpus": args.cpus,
        "jvm": [f"-Xmx{config.memory}M", *config.jvm],
        "variants": inputs.builds(),
        "variantConfigs": inputs.configs(),
        "mods": {key: inputs.hashes["mod:" + key] for key in inputs.mods.required},
        "orders": [list(pair) for pair in orders(baseline.name, candidate.name)],
        "feature": args.feature,
        "probe": inputs.hashes.get("mod:takt_benchmark_probe"),
        "spark": args.spark,
        "sprint": args.sprint,
        "movementQueue": "movement-queue" in args.probes,
        "probes": args.probes,
        "jfr": args.jfr,
    }
    if args.workload != "worldgen":
        manifest.update(warmupTicks=WARMUP_TICKS, measureTicks=MEASUREMENT_TICKS)
    if args.scenario == "tnt":
        manifest["bursts"] = list(tnt.BURSTS)
    if args.scenario:
        manifest.update(
            scenario=args.scenario, stressPackSha256=world_digest(stress_pack)
        )
    # Capture the server settings once. The fixture itself is read-only throughout.
    files = tuple(
        name
        for name in (*PACK_FILES, *PACK_DIRS, WORLD)
        if name != "mods" and (matrix.fixture / name).exists()
    )
    fixture = Fixture(matrix.fixture, files)
    settings = {
        name: world_digest(matrix.fixture / name)
        for name in ("config", "defaultconfigs")
    }
    if "server.properties" in files:
        settings["server.properties"] = digest(matrix.fixture / "server.properties")
    manifest["serverSettings"] = settings
    results.planned_runs(output, manifest)
    write_json(output / "benchmark.json", manifest)
    if args.scenario == "tnt":
        # Capture ordered traces in separate JVMs so the timed loops have no replay hooks
        replay.pair(
            "tnt",
            output / "parity",
            matrix.fixture,
            args.java,
            inputs,
            args.feature,
            args.keep_server,
        )
    previous: dict[str, RuntimeState] = {}
    for repeat, pair in enumerate(orders(*inputs.variants), 1):
        for index, variant in enumerate(pair, 1):
            target = output / f"{repeat:02d}-{index:02d}-{variant.name}"
            with Server(
                fixture, config, results=target, keep=args.keep_server
            ) as instance:
                directory = instance.directory
                if world_digest(directory / WORLD) != metadata["worldSha256"]:
                    raise ValueError("Working world changed")
                for name, expected in settings.items():
                    path = directory / name
                    if (
                        digest(path) if path.is_file() else world_digest(path)
                    ) != expected:
                        raise ValueError(f"Fixture settings changed: {name}")
                inputs.install(directory, variant)
                if args.scenario:
                    pack = directory / WORLD / "datapacks/takt_stress"
                    shutil.copytree(stress_pack, pack)
                    if world_digest(pack) != manifest["stressPackSha256"]:
                        raise ValueError("Scenario datapack changed")
                print(f"Starting {target.name}", flush=True)
                console = start_benchmark(args, instance)
                state = RuntimeState.capture(instance, variant)
                write_json(target / "runtime.json", state.as_dict())
                verify_activation(state, variant, inputs, previous, args.feature)
                if args.workload == "worldgen":
                    measure_worldgen(args, directory, console)
                else:
                    execute_workload(args, directory, console)
                instance.stop()
                collect_results(directory, target)
            results.read_measurement(
                results.RunPath(target, variant.name), manifest, metrics
            )
            (target / results.COMPLETE).write_text(
                results.completion(target, manifest), encoding="utf-8"
            )
