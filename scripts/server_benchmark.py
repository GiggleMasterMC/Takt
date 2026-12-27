"""Run matched workloads with and without Takt on a local modded server"""

# pyright: strict

from __future__ import annotations

import argparse
from collections.abc import Callable, Generator, Sequence
from contextlib import contextmanager
import ctypes
from ctypes import wintypes
from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys
from time import monotonic, monotonic_ns, sleep
from typing import cast

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import benchmark_report as results
import benchmark_tnt as tnt
from benchmark_stress import (
    BRIDGE_PLAYER,
    MAX_STRESS_TICKS,
    SCENARIOS,
    create_stress_pack,
    has_bridge,
    wanted_counts,
)
from benchmark_workload import BUILDER, FARMER, FIGHTER, STATS, WALKERS, create_pack
from tools.server import Console, Fixture, Server, ServerConfig
from tools.server.config import (
    LOCAL,
    LOOPBACK,
    java_executable,
    local_port,
    write_properties,
)
from tools.server.mods import installed_mods, mod_id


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


class Arguments(argparse.Namespace):
    keep_server: bool = False
    action: Callable[[Arguments], None]
    java: Path
    cpus: tuple[int, ...]
    source: Path
    datapacks: Path | None
    fixture: Path
    output: Path
    without_takt: bool
    variant: list[tuple[str, Path]]
    variant_config: list[tuple[str, Path]]
    probe: Path | None
    warmup: int
    ticks: int
    repeats: int
    jfr: bool
    spark: bool
    sprint: bool
    movement_queue: bool
    workload: str
    scenario: str | None = None
    dimension: str
    center: Sequence[int]
    radius: int


def write_json(path: Path, value: object) -> None:
    path.write_text(json.dumps(value, indent=4) + "\n", encoding="utf-8")


def digest(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def world_digest(directory: Path) -> str:
    world = hashlib.sha256()
    for file in sorted(directory.rglob("*")):
        if file.is_file() and file.name != "session.lock":
            world.update(file.relative_to(directory).as_posix().encode())
            world.update(digest(file).encode())
    return world.hexdigest()


def configure_mods(directory: Path) -> None:
    # Simple Voice Chat opens a separate UDP listener even when Minecraft uses port zero
    port = local_port(socket.SOCK_DGRAM)
    write_properties(
        directory / "config/voicechat/voicechat-server.properties",
        {
            "bind_address": LOOPBACK,
            "port": port,
            "voice_host": f"{LOOPBACK}:{port}",
        },
    )
    spark = directory / "config/spark/config.json"
    spark.parent.mkdir(parents=True, exist_ok=True)
    config = (
        cast(dict[str, object], json.loads(spark.read_text(encoding="utf-8")))
        if spark.is_file()
        else {}
    )
    config["backgroundProfiler"] = False
    write_json(spark, config)


@contextmanager
def pinned_process(cpus: tuple[int, ...]) -> Generator[None]:
    if sys.platform == "linux":
        allowed = os.sched_getaffinity(0)
        requested = set(cpus)
        if not requested.issubset(allowed):
            raise ValueError(
                f"CPUs {cpus} are outside the process affinity mask {sorted(allowed)}"
            )
        core_ids = {
            Path(f"/sys/devices/system/cpu/cpu{cpu}/topology/thread_siblings_list")
            .read_text(encoding="utf-8")
            .strip()
            for cpu in cpus
        }
        if len(core_ids) != len(cpus):
            raise ValueError("Select one CPU per physical core")
        os.sched_setaffinity(0, requested)
        try:
            yield
        finally:
            os.sched_setaffinity(0, allowed)
        return
    if sys.platform != "win32":
        raise ValueError("CPU affinity is supported on Windows and Linux")

    # Child processes inherit the launcher's temporary affinity mask on Windows
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.GetCurrentProcess.restype = wintypes.HANDLE
    kernel.GetProcessAffinityMask.argtypes = (
        wintypes.HANDLE,
        ctypes.POINTER(ctypes.c_size_t),
        ctypes.POINTER(ctypes.c_size_t),
    )
    kernel.SetProcessAffinityMask.argtypes = (wintypes.HANDLE, ctypes.c_size_t)
    process = kernel.GetCurrentProcess()
    allowed, system = ctypes.c_size_t(), ctypes.c_size_t()
    if not kernel.GetProcessAffinityMask(
        process, ctypes.byref(allowed), ctypes.byref(system)
    ):
        raise ctypes.WinError(ctypes.get_last_error())
    mask = sum(1 << cpu for cpu in cpus)
    if mask & ~allowed.value:
        raise ValueError(
            f"CPUs {cpus} are outside the process affinity mask {allowed.value:#x}"
        )
    get_cores = kernel.GetLogicalProcessorInformationEx
    get_cores.argtypes = (ctypes.c_int, ctypes.c_void_p, ctypes.POINTER(wintypes.DWORD))
    get_cores.restype = wintypes.BOOL
    record_size = wintypes.DWORD()
    get_cores(0, None, ctypes.byref(record_size))
    records = ctypes.create_string_buffer(record_size.value)
    if not get_cores(0, records, ctypes.byref(record_size)):
        raise ctypes.WinError(ctypes.get_last_error())
    # The core record header is followed by a GROUP_AFFINITY for its logical CPUs
    offset = 0
    matched = 0
    while offset < record_size.value:
        kind, length = (ctypes.c_uint32 * 2).from_buffer(records, offset)
        if kind == 0:
            core = ctypes.c_size_t.from_buffer(records, offset + 32).value
            group = ctypes.c_uint16.from_buffer(
                records, offset + 32 + ctypes.sizeof(ctypes.c_size_t)
            ).value
            if group == 0 and mask & core:
                matched += 1
        offset += length
    if matched != len(cpus):
        raise ValueError(
            "Select one CPU per physical core in the first Windows processor group"
        )
    if not kernel.SetProcessAffinityMask(process, mask):
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        yield
    finally:
        if not kernel.SetProcessAffinityMask(process, allowed.value):
            raise ctypes.WinError(ctypes.get_last_error())


def benchmark_config(args: Arguments) -> ServerConfig:
    options: list[str] = list(JVM)
    if args.scenario == "tnt":
        options.append("-Dtaktbench.tnt=true")
    if args.movement_queue:
        options.extend(
            ("--add-opens=java.base/java.util=ALL-UNNAMED", "-Dtaktbench.movement=true")
        )
    return ServerConfig(
        java=args.java,
        memory=8192,
        view_distance=4,
        simulation_distance=4,
        jvm=tuple(options),
        startup_timeout=180,
    )


def start_benchmark(args: Arguments, instance: Server) -> Console:
    instance.properties.update({"level-name": WORLD, "motd": "Takt Benchmark"})
    configure_mods(instance.directory)
    return instance.start("bench-console.log", launch_context=pinned_process(args.cpus))


def prepare(args: Arguments) -> None:
    source = args.source.resolve()
    fixture = args.fixture.resolve()
    if fixture.is_relative_to(source) or source.is_relative_to(fixture):
        raise ValueError(
            "The source pack and prepared fixture must be separate directories"
        )
    if fixture.exists():
        raise FileExistsError(fixture)
    files = (*PACK_FILES, *(name for name in PACK_DIRS if (source / name).is_dir()))
    original = Fixture(source, files)
    with Server(
        original, benchmark_config(args), results=LOCAL / "results/prepare"
    ) as instance:
        prepare_world(args, instance)
        fixture.mkdir(parents=True)
        try:
            shutil.copytree(instance.directory, fixture, dirs_exist_ok=True)
        except BaseException:
            shutil.rmtree(fixture)
            raise
    print(f"Prepared {fixture}", flush=True)


def prepare_world(args: Arguments, instance: Server) -> None:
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
    console.expect(r"TaktBuild joined the game", 60)
    console.send("list")
    players = console.expect(r"There are \d+ of a max of \d+ players online: (.*)")
    for player in (*WALKERS, FIGHTER, FARMER, BUILDER):
        if player not in players[1]:
            raise AssertionError(f"Carpet bot {player} is missing, see {console.log}")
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
            rf"{BRIDGE_PLAYER} joined the game",
            60,
        )
        console.query(
            "execute in minecraft:overworld run function takt_stress:bridge/start",
            r"TAKT_STRESS_BRIDGE_STARTED",
        )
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


def start_profiles(args: Arguments, directory: Path, console: Console) -> None:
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


def stop_profiles(args: Arguments, directory: Path, console: Console) -> None:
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


def execute_workload(args: Arguments, directory: Path, console: Console) -> None:
    initial: dict[str, int] | None = None
    freeze_flow = args.scenario in ("moving-drops", "tnt") and args.sprint
    if args.scenario:
        initial = spawn_stress(console, args.scenario, freeze_flow=freeze_flow)
        sample = stress_counts
    else:
        spawn_workload(console)
        sample = work_counts
    warm_blasts = blasts = 0
    if args.probe:
        warm_blasts = probe_ticks(console, args.warmup, args.sprint)
        if args.movement_queue:
            (directory / "taktbench-ticks.csv").rename(
                directory / "taktbench-warmup-ticks.csv"
            )
    else:
        # Smoke mode checks in-world actions before the independent tick probe is installed
        sleep(args.warmup / 20)
    start_profiles(args, directory, console)
    before = sample(console)
    if args.probe:
        blasts = probe_ticks(console, args.ticks, args.sprint)
    else:
        sleep(args.ticks / 20)
    after = sample(console)
    if before.keys() != after.keys():
        raise AssertionError(
            f"Work counters changed from {before} to {after}. See {console.log}"
        )
    counts = {key: after[key] - before[key] for key in before}
    observations = {"before": before, "after": after, "delta": counts}
    if initial is not None:
        observations["initial"] = initial
    stop_profiles(args, directory, console)
    if args.scenario == "tnt":
        # Reject a failed wave before arming either large burst
        tnt.validate_waves(before, args.warmup, warm_blasts)
        tnt.validate_waves(counts, args.ticks, blasts)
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


def measure_worldgen(args: Arguments, directory: Path, console: Console) -> None:
    # Each worker gets the same copied world and a target far from the mixed workload
    x, z = args.center
    console.query(f"chunky world {args.dimension}", r"World changed")
    console.query("chunky shape circle", r"Shape changed")
    console.query(f"chunky center {x} {z}", r"Center changed")
    console.query(f"chunky radius {args.radius}", r"Radius changed")
    sleep(args.warmup / 20)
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


@dataclass(frozen=True)
class BenchmarkInput:
    path: Path
    sha256: str

    @classmethod
    def snapshot(cls, source: Path, target: Path) -> "BenchmarkInput":
        original = cls(source, digest(source))
        original.install(target)
        return cls(target, original.sha256)

    def install(self, target: Path) -> None:
        shutil.copy2(self.path, target)
        if digest(target) != self.sha256:
            raise ValueError(f"Benchmark input differs from its original: {target}")


def run(args: Arguments) -> None:
    variants: dict[str, Path | None] = {"control": None} if args.without_takt else {}
    jars = dict(args.variant)
    variants.update(jars)
    configs = dict(args.variant_config)
    if not variants:
        raise ValueError("Choose at least one variant or --without-takt")
    labels = list(variants)
    names = {label.casefold() for label in labels}
    if len(names) != len(args.variant) + int(args.without_takt) or "probe" in names:
        raise ValueError(
            "Variant labels must be unique ignoring case and cannot be 'probe'"
        )
    if len(configs) != len(args.variant_config) or configs.keys() - jars.keys():
        raise ValueError(
            "Each config must match one variant, with at most one config per variant"
        )
    if (
        args.workload != "worldgen"
        and not args.probe
        and (args.repeats != 1 or len(variants) != 1)
    ):
        raise ValueError("The tick probe is required for measured comparisons")
    if (args.sprint or args.movement_queue) and (
        not args.probe or args.workload == "worldgen"
    ):
        raise ValueError(
            "Sprint and movement tracing require a tick probe and a mixed or stress workload"
        )
    if args.scenario and args.workload != "stress":
        raise ValueError("--scenario requires --workload stress")
    if args.workload == "stress":
        args.scenario = args.scenario or "combined"
        if args.scenario == "tnt":
            tnt.validate_interval(args.warmup, args.ticks, args.sprint)
        if args.warmup + args.ticks > MAX_STRESS_TICKS:
            raise ValueError(
                f"Stress warm-up and measurement together must fit in {MAX_STRESS_TICKS} ticks"
            )
    if args.workload == "worldgen" and not re.fullmatch(
        r"[a-z0-9_.-]+:[a-z0-9_./-]+", args.dimension
    ):
        raise ValueError(
            "Use a Minecraft resource identifier for the worldgen dimension"
        )
    fixture = args.fixture.resolve()
    output = args.output.resolve()
    if output.is_relative_to(fixture) or fixture.is_relative_to(output):
        raise ValueError("The results and fixture must be separate directories")
    metadata = cast(
        dict[str, object],
        json.loads((fixture / "takt-bench-fixture.json").read_text(encoding="utf-8")),
    )
    if world_digest(fixture / WORLD) != metadata.get("worldSha256"):
        raise ValueError(f"Benchmark fixture world changed: {fixture / WORLD}")
    if {
        jar.name: digest(jar) for jar in sorted((fixture / "mods").glob("*.jar"))
    } != metadata.get("mods"):
        raise ValueError(f"Benchmark fixture modpack changed: {fixture / 'mods'}")
    for name, jar in variants.items():
        if jar is not None and mod_id(jar) != "takt":
            raise ValueError(f"Variant {name} is not a Takt JAR")
    if args.probe and mod_id(args.probe) != "takt_benchmark_probe":
        raise ValueError(f"Expected a Takt benchmark probe JAR: {args.probe}")
    config = benchmark_config(args)
    output.mkdir(parents=True)
    # Snapshot all variants before starting the first JVM so rebuilds cannot change a later run
    inputs = output / "inputs"
    inputs.mkdir()
    builds = {
        name: BenchmarkInput.snapshot(jar, inputs / f"{name}.jar")
        for name, jar in jars.items()
    }
    settings = {
        name: BenchmarkInput.snapshot(config, inputs / f"{name}.properties")
        for name, config in configs.items()
    }
    probe: BenchmarkInput | None = None
    if args.probe and args.workload != "worldgen":
        probe = BenchmarkInput.snapshot(args.probe, inputs / "probe.jar")
    stress_pack: Path | None = None
    if args.scenario:
        stress_pack = inputs / "takt_stress"
        create_stress_pack(stress_pack, args.scenario)
    # Rotation gives each variant every run position when the round count covers all labels
    offsets = (round_index % len(labels) for round_index in range(args.repeats))
    orders = [labels[offset:] + labels[:offset] for offset in offsets]
    manifest: dict[str, object] = {
        "fixture": metadata,
        "workload": args.workload,
        "cpus": args.cpus,
        "jvm": [f"-Xmx{config.memory}M", *config.jvm],
        "warmupTicks": args.warmup,
        "measureTicks": args.ticks,
        "variants": {
            name: builds[name].sha256 if name in builds else None for name in labels
        },
        "variantConfigs": {name: config.sha256 for name, config in settings.items()},
        "orders": orders,
        "probe": probe.sha256 if probe else None,
        "spark": args.spark,
        "sprint": args.sprint,
        "movementQueue": args.movement_queue,
        "jfr": args.jfr,
        **(
            {
                "scenario": args.scenario,
                "stressPackSha256": world_digest(stress_pack),
            }
            if stress_pack
            else {}
        ),
    }
    write_json(output / "benchmark.json", manifest)
    for repeat, order in enumerate(orders):
        for index, name in enumerate(order):
            target = output / f"{repeat + 1:02d}-{index + 1:02d}-{name}"
            with Server(
                Fixture(fixture), config, results=target, keep=args.keep_server
            ) as instance:
                directory = instance.directory
                if name in builds:
                    builds[name].install(directory / "mods/takt.jar")
                if name in settings:
                    (directory / "config").mkdir(exist_ok=True)
                    settings[name].install(directory / "config/takt.properties")
                if probe:
                    probe.install(directory / "mods/takt-benchmark-probe.jar")
                if stress_pack:
                    shutil.copytree(
                        stress_pack, directory / WORLD / "datapacks/takt_stress"
                    )
                print(f"Starting {target.name}", flush=True)
                console = start_benchmark(args, instance)
                if args.workload == "worldgen":
                    measure_worldgen(args, directory, console)
                else:
                    execute_workload(args, directory, console)
                instance.stop()
                collect_results(directory, target)

            if args.workload != "worldgen" and probe is None:
                results.read_actions(
                    target / "taktbench-workload.json",
                    args.scenario,
                    args.ticks,
                    args.warmup,
                    args.sprint,
                )
                continue
            # The server has stopped. Validate the same files the report will read
            results.read_measurement(
                results.RunPath(target, name), manifest, args.scenario
            )
            (target / results.COMPLETE).touch(exist_ok=False)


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


def cpu_list(value: str) -> tuple[int, ...]:
    cpus = tuple(int(index) for index in value.split(","))
    if (
        len(cpus) != CPU_COUNT
        or len(set(cpus)) != CPU_COUNT
        or min(cpus) < 0
        or (sys.platform == "win32" and max(cpus) >= 64)
    ):
        raise argparse.ArgumentTypeError("Provide three distinct CPU indexes")
    return cpus


def variant(value: str) -> tuple[str, Path]:
    label, separator, path = value.partition("=")
    if not separator or not re.fullmatch(r"[a-zA-Z0-9_-]+", label) or not path:
        raise argparse.ArgumentTypeError("Variants use label=path-to.jar")
    return label, Path(path)


def positive_int(value: str) -> int:
    number = int(value)
    if number <= 0:
        raise argparse.ArgumentTypeError("Enter a positive integer")
    return number


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java", type=Path, help="Java 25 executable from a JDK")
    parser.add_argument(
        "--cpus",
        type=cpu_list,
        required=True,
        help="Three CPU indexes on separate cores",
    )
    commands = parser.add_subparsers(dest="command", required=True)
    setup = commands.add_parser(
        "prepare", help="Prepare a removable test world from a local modpack"
    )
    setup.add_argument("--source", type=Path, required=True)
    setup.add_argument(
        "--datapacks", type=Path, help="Copies only the datapacks from the local world"
    )
    setup.add_argument(
        "--fixture",
        type=Path,
        default=LOCAL / "fixtures/modpack",
        help="New directory for the sealed benchmark fixture",
    )
    setup.set_defaults(action=prepare, movement_queue=False)
    bench = commands.add_parser(
        "run",
        help="Measure versions sequentially, resetting the same world before each run",
    )
    bench.add_argument("--keep-server", action="store_true")
    bench.add_argument("--fixture", type=Path, default=LOCAL / "fixtures/modpack")
    bench.add_argument("--output", type=Path, default=LOCAL / "results/benchmark")
    bench.add_argument(
        "--workload", choices=("mixed", "stress", "worldgen"), default="mixed"
    )
    bench.add_argument(
        "--scenario", choices=SCENARIOS, help="Stress scenario (default: combined)"
    )
    bench.add_argument(
        "--dimension", default="minecraft:the_nether", help="Worldgen dimension"
    )
    bench.add_argument(
        "--center",
        nargs=2,
        type=int,
        default=(4096, 4096),
        metavar=("X", "Z"),
        help="Worldgen center in blocks",
    )
    bench.add_argument(
        "--radius", type=positive_int, default=192, help="Worldgen radius in blocks"
    )
    bench.add_argument("--variant", action="append", type=variant, default=[])
    bench.add_argument(
        "--without-takt",
        action="store_true",
        help="Add a control run without a Takt JAR",
    )
    bench.add_argument(
        "--variant-config",
        action="append",
        type=variant,
        default=[],
        help="label=path to that variant's takt.properties",
    )
    bench.add_argument(
        "--probe",
        type=Path,
        help="Takt benchmark probe JAR. Omit only for a one-variant smoke run",
    )
    bench.add_argument(
        "--warmup", type=positive_int, default=7200, help="Warm-up ticks"
    )
    bench.add_argument(
        "--ticks", type=positive_int, default=2400, help="Measured ticks"
    )
    bench.add_argument(
        "--repeats",
        type=positive_int,
        default=2,
        help="Runs per variant, rotating order each round",
    )
    bench.add_argument(
        "--jfr",
        action="store_true",
        help="Save a local JFR recording for each measurement",
    )
    bench.add_argument(
        "--spark",
        action="store_true",
        help="Save a local Spark execution profile for each measurement",
    )
    bench.add_argument(
        "--sprint", action="store_true", help="Run mixed or stress ticks without pacing"
    )
    bench.add_argument(
        "--movement-queue",
        action="store_true",
        help="Trace movement queue occupancy and growth per tick",
    )
    bench.set_defaults(action=run)
    args = parser.parse_args(namespace=Arguments())
    if sys.platform not in {"win32", "linux"}:
        parser.error("This launcher sets CPU affinity on Windows and Linux")
    args.java = args.java.resolve() if args.java else java_executable()
    args.action(args)


if __name__ == "__main__":
    main()
