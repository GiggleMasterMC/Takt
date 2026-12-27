"""Compare VerticalScan implementations on the same ordered Nether decorations"""

import json
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZipFile

from tools.analysis.report import (
    MIXED_COLUMNS,
    as_list,
    as_object,
    read_json,
    read_metrics,
    read_tick_times,
    tick_start_summary,
    timing_stats,
)
from tools.benchmark.inputs import digest, world_digest, write_json
from tools.benchmark.platform import configure_mods, pinned_process
from tools.benchmark.schedule import MEASUREMENT_TICKS, WARMUP_TICKS, orders
from tools.server import Console, Fixture, Server, ServerConfig
from tools.server.config import LOCAL
from tools.server.mods import installed_mods
from tools.takt import RuntimeState
from tools.variant import ResolvedVariant, Variant


EXPERIMENT = LOCAL / "experiments/vertical"
WORLD = "benchmark-world"
SCAN_CLASS = "io/github/smolblackhole/takt/features/environmentscan/VerticalScan.class"
TRIGGER = "execute in minecraft:the_nether run forceload add 640 0"
SCAN_FILES = ("ordered.txt", "states.txt", "counts.txt")
PROBE_FILES = ("metrics.json", "ticks.csv")
SCAN_TPS = 200
EXPECTED_SCANS = 1_565_912
EXPECTED_HITS = 9_667
EXPECTED_DRAWS = 6_673_506


def build_candidate(java: Path, source: Path, baseline: Path, candidate: Path) -> None:
    """Compile the experiment independently and replace exactly one class"""
    cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    minecraft = cache / "caches/fabric-loom/26.3/minecraft-common.jar"
    if not minecraft.is_file():
        raise FileNotFoundError(f"Build Takt with Gradle first, missing {minecraft}")
    with TemporaryDirectory(dir=candidate.parent) as classes:
        subprocess.run(
            [
                java.with_name("javac" + java.suffix),
                "-proc:none",
                "-cp",
                os.pathsep.join((str(minecraft), str(baseline))),
                "-d",
                classes,
                source,
            ],
            check=True,
        )
        replacement = (Path(classes) / SCAN_CLASS).read_bytes()
        with ZipFile(baseline) as original:
            if original.read(SCAN_CLASS) == replacement:
                raise ValueError("Both builds use the same VerticalScan class")
            with ZipFile(candidate, "x") as result:
                for entry in original.infolist():
                    data = (
                        replacement
                        if entry.filename == SCAN_CLASS
                        else original.read(entry)
                    )
                    result.writestr(entry, data)


def freeze_inputs(experiment: Path, inputs: Path, java: Path) -> dict[str, str]:
    reference = experiment / "reference"
    expected: dict[str, str] = {}
    for row in (experiment / "mods.txt").read_text(encoding="utf-8").splitlines():
        name, checksum = row.rsplit(" ", 1)
        expected[name] = checksum
    expected.pop("takt.jar")
    replacement = installed_mods(experiment).get("incendium")
    if not replacement:
        raise FileNotFoundError(f"Missing reference Incendium JAR in {experiment}")
    inputs.mkdir()
    mods = inputs / "mods"
    mods.mkdir()
    for jar in (
        replacement,
        reference / "mods/probe.jar",
        reference / "mods/takt-benchmark-probe.jar",
    ):
        if digest(jar) != expected.get(jar.name):
            raise ValueError(f"Wrong reference JAR: {jar}")
        shutil.copyfile(jar, mods / jar.name)
    for file in (
        reference / "ordered.txt",
        reference / "states.txt",
        experiment / "VerticalScan.java",
        experiment / "takt.properties",
    ):
        shutil.copyfile(file, inputs / file.name)
    current = Variant.current().build
    if current is None or not current.is_file():
        raise FileNotFoundError(f"Missing current Takt build: {current}")
    baseline = inputs / "current.jar"
    shutil.copyfile(current, baseline)
    build_candidate(java, inputs / "VerticalScan.java", baseline, inputs / "setY.jar")
    return expected


def validate_scans(run: Path, reference: Path) -> int:
    """Check every placement, RNG and block hash before reading worker time"""
    for name in ("ordered.txt", "states.txt"):
        if (run / name).read_bytes() != (reference / name).read_bytes():
            raise ValueError(f"Different vertical scan results in {run / name}")
    ordered = [
        tuple(map(int, row.split()))
        for row in (run / "ordered.txt").read_text(encoding="utf-8").splitlines()
    ]
    blocks = (run / "states.txt").read_text(encoding="utf-8").splitlines()
    totals = tuple(sum(row[index] for row in ordered) for index in (2, 3, 5))
    if (
        len(blocks) != 44
        or len(ordered) != 72
        or totals != (EXPECTED_SCANS, EXPECTED_HITS, EXPECTED_DRAWS)
    ):
        raise ValueError(f"Incorrect fixed-order workload in {run}: {totals}")
    counts = [
        tuple(map(int, row.split()[:6]))
        for row in (run / "counts.txt").read_text(encoding="utf-8").splitlines()
    ]
    if (
        sum(row[0] for row in counts) != EXPECTED_SCANS
        or sum(row[4] for row in counts) != EXPECTED_HITS
    ):
        raise ValueError(f"Scan counters differ in {run}")
    return sum(row[5] for row in counts)


def measure(console: Console, directory: Path, rate: int) -> None:
    # Give C2ME time to make the trigger chunk entity-ticking before the probe ends
    console.send(f"tick rate {rate}")
    console.send("gamerule spawn_mobs false")
    for ticks in (WARMUP_TICKS, MEASUREMENT_TICKS):
        console.query(
            f"taktbench start {ticks}", rf"TAKT_BENCH_STARTED ticks={ticks}\b"
        )
        if ticks == MEASUREMENT_TICKS:
            if "SCAN_END" in console.read_log() or any(
                (directory / f).exists() for f in SCAN_FILES
            ):
                raise ValueError("Vertical scans ran before the measured interval")
            console.send(TRIGGER)
            event = console.expect(r"SCAN_END \d+|TAKT_BENCH_(?:DONE|FAILED)", 240)
            if event[0] != "SCAN_END 72":
                raise ValueError(
                    f"Missing fixed-order generation in the measurement: {event[0]}"
                )
        result = console.expect(
            r"TAKT_BENCH_(?:DONE ticks=\d+|FAILED)|SCAN_END \d+", ticks / 8 + 120
        )
        if result[0] != f"TAKT_BENCH_DONE ticks={ticks}":
            raise ValueError(f"Unexpected probe result: {result[0]}")
        if ticks == WARMUP_TICKS:
            for suffix in PROBE_FILES:
                (directory / f"taktbench-{suffix}").rename(
                    directory / f"taktbench-warmup-{suffix}"
                )


def summarize(run: Path, reference: Path) -> dict[str, object]:
    nanos = validate_scans(run, reference)
    read_metrics(run / "taktbench-warmup-metrics.json", WARMUP_TICKS)
    read_tick_times(run / "taktbench-warmup-ticks.csv", WARMUP_TICKS)
    metrics = read_metrics(run / "taktbench-metrics.json", MEASUREMENT_TICKS)
    ticks = read_tick_times(run / "taktbench-ticks.csv", MEASUREMENT_TICKS)
    times = timing_stats([tick.nanos for tick in ticks])
    values = tuple(t / 1e6 for t in times) + metrics.values
    return {
        "run": run.name,
        "workerMs": nanos / 1e6,
        "wallMs": metrics.wall_nanos / 1e6,
        "worstTick": max(ticks, key=lambda tick: tick.nanos).tick,
        "tickStarts": tick_start_summary(ticks),
        **dict(zip(MIXED_COLUMNS, values, strict=True)),
    }


def run(
    fixture: Path,
    output: Path,
    java: Path,
    cpus: tuple[int, ...],
    *,
    experiment: Path = EXPERIMENT,
    rate: int = SCAN_TPS,
) -> None:
    fixture = fixture.resolve(strict=True)
    experiment = experiment.resolve(strict=True)
    output = output.resolve()
    if output.is_relative_to(fixture) or output.is_relative_to(experiment):
        raise ValueError("Keep results outside the fixture and experiment")
    metadata = read_json(fixture / "takt-bench-fixture.json")
    if world_digest(fixture / WORLD) != metadata["worldSha256"]:
        raise ValueError("The fixed-order fixture world changed")
    if {p.name: digest(p) for p in (fixture / "mods").glob("*.jar")} != metadata[
        "mods"
    ]:
        raise ValueError("The fixed-order fixture modpack changed")
    output.mkdir(parents=True)
    with TemporaryDirectory(dir=output) as temporary:
        inputs = Path(temporary) / "inputs"
        expected = freeze_inputs(experiment, inputs, java)
        frozen = {p: digest(p) for p in inputs.rglob("*") if p.is_file()}
        variants = [
            Variant(
                name, inputs / f"{name}.jar", config=inputs / "takt.properties"
            ).resolve()
            for name in ("current", "setY")
        ]
        schedule = [v for pair in orders(*variants) for v in pair]
        manifest = {
            "schedule": [v.name for v in schedule],
            "warmupTicks": WARMUP_TICKS,
            "measureTicks": MEASUREMENT_TICKS,
            "cpus": cpus,
            "targetTps": rate,
            "fixture": metadata,
            "inputs": {
                str(p.relative_to(inputs)): value for p, value in frozen.items()
            },
        }
        write_json(output / "manifest.json", manifest)
        config = ServerConfig(
            java=java,
            memory=8192,
            view_distance=4,
            simulation_distance=4,
            jvm=(
                "-Xms2G",
                f"-XX:ActiveProcessorCount={len(cpus)}",
                "-Dfile.encoding=UTF-8",
            ),
            startup_timeout=180,
        )
        results: list[dict[str, object]] = []
        for index, variant in enumerate(schedule, 1):
            target = output / f"{index}-{variant.name}"
            print(f"Vertical scans {index}/{len(schedule)}: {target}", flush=True)
            with Server(Fixture(fixture), config, results=target) as server:
                directory = server.directory
                variant.install(directory)
                for jar in (inputs / "mods").glob("*.jar"):
                    shutil.copyfile(jar, directory / "mods" / jar.name)
                verify_copy(directory, variant, metadata, expected, frozen)
                configure_mods(directory)
                console = server.start(
                    "bench-console.log", launch_context=pinned_process(cpus)
                )
                state = RuntimeState.capture(server, variant)
                write_json(target / "runtime.json", state.as_dict())
                state.validate(variant, installed_mods(directory / "mods"), ())
                if not state.features["mixin.environmentscan"].enabled:
                    raise ValueError("Vertical scan optimization is disabled")
                try:
                    measure(console, directory, rate)
                    server.stop()
                finally:
                    for name in (
                        *SCAN_FILES,
                        *[p.name for p in directory.glob("taktbench-*")],
                    ):
                        if (directory / name).is_file():
                            shutil.copyfile(directory / name, target / name)
            results.append(summarize(target, inputs))
    write_json(output / "vertical.json", results)


def report(output: Path) -> None:
    manifest = read_json(output / "manifest.json")
    schedule = [name for pair in orders("current", "setY") for name in pair]
    if (
        manifest.get("schedule") != schedule
        or manifest.get("warmupTicks") != WARMUP_TICKS
        or manifest.get("measureTicks") != MEASUREMENT_TICKS
    ):
        raise ValueError("Invalid vertical scan schedule")
    path = output / "vertical.json"
    if not path.is_file():
        raise ValueError(f"Incomplete vertical comparison: {output}")
    rows = [
        as_object(row, path.name)
        for row in as_list(json.loads(path.read_bytes()), path.name)
    ]
    expected = [f"{i}-{name}" for i, name in enumerate(schedule, 1)]
    if [row.get("run") for row in rows] != expected:
        raise ValueError("Incomplete or reordered vertical scan results")
    for row in rows:
        print(
            f"{row['run']}  worker ms={row['workerMs']}  wall ms={row['wallMs']}  worst tick={row['worstTick']}"
        )
        print("  " + " | ".join(f"{key}={row[key]}" for key in MIXED_COLUMNS))


def verify_copy(
    directory: Path,
    variant: ResolvedVariant,
    metadata: dict[str, object],
    expected: dict[str, str],
    frozen: dict[Path, str],
) -> None:
    for path, checksum in frozen.items():
        if digest(path) != checksum:
            raise ValueError(f"Changed frozen input: {path}")
    if world_digest(directory / WORLD) != metadata["worldSha256"]:
        raise ValueError("The copied world changed")
    if (
        variant.build is None
        or (directory / "config/takt.properties").read_bytes() != variant.config
    ):
        raise ValueError("The copied Takt configuration changed")
    actual = {p.name: digest(p) for p in (directory / "mods").glob("*.jar")}
    if actual != {**expected, "takt.jar": frozen[variant.build]}:
        raise ValueError("Working modpack differs from the fixed-order reference")
