"""Plan a local comparison before starting any JVM"""

import argparse
from dataclasses import replace
from pathlib import Path
import random
import sys

from tools.analysis.cli import result_path
from tools.analysis.report import report
from tools.benchmark import replay, runner, schedule
from tools.benchmark.discovery import catalog
from tools.benchmark.scenario import (
    Definition,
    Generation,
    Scenario,
    PacedScan,
    TickMode,
)
from tools.environment import ModSelection
from tools.matrix import LIBS, Matrix, environments, fixture_path, local_path
from tools.server.config import java_executable
from tools.variant import Variant


def cpu_list(value: str) -> tuple[int, ...]:
    cpus = tuple(int(index) for index in value.split(","))
    if (
        len(cpus) != runner.CPU_COUNT
        or len(set(cpus)) != runner.CPU_COUNT
        or min(cpus) < 0
        or (sys.platform == "win32" and max(cpus) >= 64)
    ):
        raise argparse.ArgumentTypeError("Provide three distinct CPU indexes")
    return cpus


def comparison(args: argparse.Namespace, feature: str | None) -> schedule.Comparison:
    current = Variant.from_jar(args.build, "B") if args.build else Variant.current("B")
    if feature:
        if args.config:
            raise ValueError("Choose a feature or a config pair")
        return schedule.Comparison(
            replace(current, name="A").disable(feature),
            current.enable(feature),
        )
    if args.config:
        return schedule.Comparison(
            replace(current, name="A", config=args.config[0]),
            replace(current, config=args.config[1]),
        )
    baseline = (
        Variant.from_jar(args.baseline, "A")
        if args.baseline
        else Variant.without_takt("A")
    )
    return schedule.Comparison(baseline, current)


def show_comparison(pair: schedule.Comparison) -> None:
    for variant in pair.resolve():
        settings = " ".join(
            f"{entry.id}={entry.enabled}" for entry in variant.overrides
        )
        print(f"{variant.name}  {variant.build or 'without Takt'}  {settings}")
        if not variant.overrides:
            continue
        selected = {entry.id for entry in variant.overrides}
        enabled = variant.enabled
        for key, spec in variant.features.items():
            if spec.parent is None:
                continue
            if key in selected and spec.parent not in enabled:
                print(f"  {key} blocked by {spec.parent}")
            elif spec.parent in selected:
                print(f"  {key}={key in enabled}")


def loads(definition: type[Definition], options: list[str]) -> tuple[int | None, ...]:
    if not options:
        return (None,)
    if not issubclass(definition, Scenario) or not definition.parameter:
        raise ValueError(f"{definition.__name__} does not accept a load parameter")
    values: list[int] = []
    for option in options:
        key, _, raw = option.partition("=")
        if key != definition.parameter or not raw.isdecimal():
            raise ValueError(f"Expected --load {definition.parameter}=N")
        value = int(raw)
        if value in values:
            raise ValueError(f"Duplicate load {option}")
        values.append(value)
    return tuple(values)


def plan(args: argparse.Namespace, java: Path) -> list[runner.Benchmark]:
    fixture = fixture_path(args.fixture)
    matrix = Matrix.load(fixture)
    scenario = args.scenario
    definition = catalog()[scenario]
    generation = issubclass(definition, Generation)
    parameters = loads(definition, args.load)
    if not generation and any(
        v is not None for v in (args.dimension, args.radius, args.center)
    ):
        raise ValueError("Region options require a generation workload")
    output = result_path(args.output or args.scenario)
    base = (
        ModSelection.pack()
        if not args.minimal
        else ModSelection.minimal("fabric-api", "carpet")
    )
    feature = args.feature
    if not (feature or args.no_feature or args.baseline or args.config):
        feature = definition.feature
    base = base.with_mods(*definition.requires)
    print(f"{scenario}: {definition.description}")
    if args.spark:
        base = base.with_mods("spark")
    choices = environments(
        base.with_mods(*args.include).without(*args.exclude), args.matrix
    )
    pair = replace(comparison(args, feature), order=args.order)
    probe = None if generation else args.probe
    sprint = (
        args.sprint if args.sprint is not None else definition.mode is TickMode.SPRINT
    )
    show_comparison(pair)
    jobs: list[runner.Benchmark] = []
    for env in choices:
        mods = matrix.resolve(env, probe=probe)
        if missing := set(definition.requires).difference(mods.required):
            raise ValueError(f"{env.name} lacks required mods: {sorted(missing)}")
        job = runner.Benchmark(
            java=java,
            cpus=args.cpus,
            fixture=fixture,
            comparison=pair,
            output=output,
            environment=env,
            probe=probe,
            scenario=scenario,
            sprint=sprint,
            continuous=args.continuous,
            spark=args.spark,
            jfr=args.jfr,
            keep_server=args.keep_server,
            dimension=args.dimension or "minecraft:the_nether",
            center=(args.center[0], args.center[1]) if args.center else (4096, 4096),
            radius=args.radius if args.radius is not None else 192,
            feature=feature,
            movement_queue=args.movement_queue,
        )
        for load in parameters:
            parts = [env.name] if args.matrix else []
            if load is not None and issubclass(definition, Scenario):
                parts.append(f"{definition.parameter}-{load}")
            path = output / "_".join(parts) if parts else output
            planned = replace(job, load=load, output=path)
            planned.validate()
            jobs.append(planned)
            print(
                f"{fixture.name}/{scenario}  {env.name}  {len(mods.jars)} JARs  "
                f"Lithium={'lithium' in mods.required}  VMP={'vmp' in mods.required}  {planned.output}"
            )
    order = " ".join(v.name for v in pair.schedule())
    warmup, measured = schedule.tick_windows(args.continuous)
    mode = "continuous sprint" if args.continuous else "sprint" if sprint else "paced"
    if generation:
        region = jobs[0].region
        prep = region.warmup()
        timing = (
            f"Chunky {region.dimension} warm-up center={prep.center} radius={prep.radius}"
            f" + measurement center={region.center} radius={region.radius}"
        )
    else:
        timing = f"{warmup} + {measured} ticks ({mode})"
    if definition.parity:
        print(
            f"Controlled {definition.parity.upper()} replay before timing: {2 * len(jobs)} separate JVMs"
        )
    print(f"{order}  {timing}  {len(jobs) * len(pair.schedule())} measured JVMs")
    return jobs


def execute(command: str, argv: list[str]) -> int:
    parser = argparse.ArgumentParser(prog=f"python -m tools {command}")
    parser.add_argument("--java", type=Path)
    if command != "replay":
        parser.add_argument("--cpus", type=cpu_list, default=(0, 2, 4))
    parser.add_argument("--fixture", default="modpack")
    if command == "prepare":
        parser.add_argument("--source", type=Path, required=True)
        parser.add_argument("--datapacks", type=Path)
        args = parser.parse_args(argv)
        runner.prepare(
            runner.Preparation(
                source=local_path(args.source),
                fixture=fixture_path(args.fixture),
                java=args.java or java_executable(),
                cpus=args.cpus,
                datapacks=args.datapacks,
            )
        )
        return 0
    parser.add_argument(
        "scenario",
        choices=("all", *replay.EXPECTED) if command == "replay" else tuple(catalog()),
    )
    parser.add_argument("--output")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--feature", help="Disable on A, enable on B")
    mode.add_argument("--baseline", type=Path, help="Reference Takt JAR for A")
    mode.add_argument("--config", type=Path, nargs=2, metavar=("A", "B"))
    parser.add_argument("--build", type=Path, help="Candidate or shared Takt JAR")
    parser.add_argument("--probe", type=Path, default=LIBS / "takt-benchmark-probe.jar")
    parser.add_argument(
        "--with", dest="include", action="append", default=[], metavar="MOD"
    )
    parser.add_argument(
        "--without", dest="exclude", action="append", default=[], metavar="MOD"
    )
    for flag in ("matrix", "plan", "keep-server"):
        parser.add_argument("--" + flag, action="store_true")
    if command == "replay":
        parser.add_argument("--pack", action="store_true")
        args = parser.parse_args(argv)
        java = args.java.resolve(strict=True) if args.java else java_executable()
        matrix = Matrix.load(fixture_path(args.fixture))
        base = (
            ModSelection.pack()
            if args.pack
            else ModSelection.minimal("fabric-api", "carpet")
        )
        choices = environments(
            base.with_mods(*args.include).without(*args.exclude), args.matrix
        )
        jobs = replay.plan(
            args.scenario,
            matrix,
            tuple(matrix.resolve(env, probe=args.probe) for env in choices),
        )
        pair = comparison(args, args.feature)
        show_comparison(pair)
        output = result_path(args.output or "replay-" + args.scenario)
        for job in jobs:
            print(f"{job.path}  {len(job.mods.jars)} JARs  A B")
        if not args.plan:
            replay.run(
                jobs, matrix.fixture, java, pair, output, args.feature, args.keep_server
            )
        return 0
    mode.add_argument(
        "--no-feature",
        action="store_true",
        help="Compare without Takt against the candidate",
    )
    parser.add_argument(
        "--order",
        type=str.upper,
        choices=list(schedule.Order),
        help="ABBA or BAAB by result name, AAAA or BBBB for single-variant controls",
    )
    parser.add_argument("--sprint", action=argparse.BooleanOptionalAction, default=None)
    parser.add_argument(
        "--continuous",
        action="store_true",
        help="Run TNT waves in one continuous sprint",
    )
    for option in (
        "minimal",
        "jfr",
        "spark",
        "movement-queue",
    ):
        parser.add_argument("--" + option, action="store_true")
    parser.add_argument("--dimension")
    parser.add_argument("--center", nargs=2, type=int)
    parser.add_argument("--radius", type=int)
    parser.add_argument("--load", action="append", default=[], metavar="NAME=N")
    args = parser.parse_args(argv)
    # Keep --plan and execution in sync without saving state between invocations
    args.order = (
        schedule.Order(args.order)
        if args.order
        else random.Random(args.output or args.scenario).choice(
            (schedule.Order.ABBA, schedule.Order.BAAB)
        )
    )
    java = args.java.resolve(strict=True) if args.java else java_executable()
    definition = catalog()[args.scenario]
    if issubclass(definition, PacedScan):
        if any(
            (
                args.load,
                args.dimension,
                args.center,
                args.radius is not None,
                args.feature,
                args.no_feature,
                args.baseline,
                args.build,
                args.config,
                args.minimal,
                args.matrix,
                args.include,
                args.exclude,
                args.spark,
                args.jfr,
                args.movement_queue,
                args.keep_server,
                args.continuous,
                args.sprint,
                args.probe != LIBS / "takt-benchmark-probe.jar",
            )
        ):
            parser.error(
                "Vertical scans require the fixed reference pack, class pair and paced ticks"
            )
        fixture = fixture_path(args.fixture)
        output = result_path(args.output or args.scenario)
        rate = 20 if args.sprint is False else definition.rate
        sequence = " ".join(args.order.sequence("current", "setY"))
        print(
            f"{fixture}  {sequence}  {rate} TPS  {schedule.WARMUP_TICKS} + {schedule.MEASUREMENT_TICKS} ticks  4 JVMs"
        )
        if not args.plan:
            definition.run(
                fixture, output, java, args.cpus, rate=rate, order=args.order
            )
        return 0
    jobs = plan(args, java)
    if args.plan:
        return 0
    runner.run(jobs[0], *jobs[1:])
    for job in jobs:
        if report(job.output, java.with_name("jfr" + java.suffix) if job.jfr else None):
            return 1
    return 0
