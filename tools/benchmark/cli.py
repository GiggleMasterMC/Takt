"""Plan a local comparison before starting any JVM"""

import argparse
from dataclasses import replace
from pathlib import Path
import sys

from tools.analysis.report import report
from tools.benchmark import replay, runner, schedule
from tools.benchmark.scenarios import vertical
from tools.benchmark.scenarios.stress import catalog, requires_sprint, scenario_names
from tools.environment import ModSelection
from tools.matrix import LIBS, Matrix, environments, fixture_path, local_path
from tools.server.config import LOCAL, java_executable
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


def plan(args: argparse.Namespace, java: Path) -> list[runner.Benchmark]:
    fixture = fixture_path(args.fixture)
    matrix = Matrix.load(fixture)
    scenario = "moving-drops" if args.scenario == "items" else args.scenario
    definition = catalog().get(scenario)
    workload = "stress" if scenario in scenario_names() else scenario
    output = result_path(args.output or args.scenario)
    base = (
        ModSelection.pack()
        if not args.minimal
        else ModSelection.minimal("fabric-api", "carpet")
    )
    feature = args.feature
    if definition:
        if not (feature or args.no_feature or args.baseline or args.config):
            feature = definition.feature
        base = base.with_mods(*definition.requires)
        print(f"{scenario}: {definition.description}")
    if args.spark:
        base = base.with_mods("spark")
    if workload == "worldgen":
        base = base.with_mods("chunky")
    choices = environments(
        base.with_mods(*args.include).without(*args.exclude), args.matrix
    )
    pair = comparison(args, feature)
    probe = None if workload == "worldgen" else args.probe
    sprint = args.sprint if args.sprint is not None else requires_sprint(scenario)
    for resolved in pair.resolve():
        settings = " ".join(
            f"{change.id}={change.enabled}" for change in resolved.overrides
        )
        print(f"{resolved.name}  {resolved.build or 'without Takt'}  {settings}")
    jobs: list[runner.Benchmark] = []
    for env in choices:
        mods = matrix.resolve(env, probe=probe)
        if definition and (
            missing := set(definition.requires).difference(mods.required)
        ):
            raise ValueError(f"{env.name} lacks required mods: {sorted(missing)}")
        job = runner.Benchmark(
            java=java,
            cpus=args.cpus,
            fixture=fixture,
            comparison=pair,
            output=output / env.name if args.matrix else output,
            environment=env,
            probe=probe,
            scenario=scenario if workload == "stress" else None,
            sprint=sprint,
            workload=workload,
            spark=args.spark,
            jfr=args.jfr,
            keep_server=args.keep_server,
            dimension=args.dimension,
            center=tuple(args.center),
            radius=args.radius,
            feature=feature,
            movement_queue=args.movement_queue,
        )
        job.validate()
        jobs.append(job)
        print(
            f"{fixture.name}/{scenario}  {env.name}  {len(mods.jars)} JARs  "
            f"Lithium={'lithium' in mods.required}  VMP={'vmp' in mods.required}  {job.output}"
        )
    order = " ".join(v.name for v in pair.schedule())
    timing = (
        "Chunky completion"
        if workload == "worldgen"
        else f"{schedule.WARMUP_TICKS} + {schedule.MEASUREMENT_TICKS} ticks ({'sprint' if sprint else 'paced'})"
    )
    if scenario == "tnt":
        print(f"Controlled TNT replay before timing: {2 * len(jobs)} separate JVMs")
    print(f"{order}  {timing}  {len(jobs) * len(pair.schedule())} measured JVMs")
    return jobs


def result_path(value: str) -> Path:
    return local_path(
        LOCAL / "results" / value if Path(value).name == value else Path(value)
    )


def execute(command: str, argv: list[str]) -> int:
    parser = argparse.ArgumentParser(prog=f"python -m tools {command}")
    if command == "report":
        parser.add_argument("result")
        parser.add_argument("--jfr-tool", type=Path)
        args = parser.parse_args(argv)
        path = result_path(args.result)
        if (path / "replays.json").exists():
            replay.report(path)
            return 0
        if (path / "manifest.json").exists():
            vertical.report(path)
            return 0
        if (path / "benchmark.json").exists():
            return report(path, args.jfr_tool)
        children = sorted(path.glob("*/benchmark.json"))
        if not children:
            raise ValueError(f"No benchmark manifest under {path}")
        return max(report(child.parent, args.jfr_tool) for child in children)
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
        choices=("all", *replay.EXPECTED)
        if command == "replay"
        else (*scenario_names(), "items", "mixed", "worldgen", "vertical"),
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
        pair.resolve()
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
    parser.add_argument("--sprint", action=argparse.BooleanOptionalAction, default=None)
    for option in (
        "minimal",
        "jfr",
        "spark",
        "movement-queue",
    ):
        parser.add_argument("--" + option, action="store_true")
    parser.add_argument("--dimension", default="minecraft:the_nether")
    parser.add_argument("--center", nargs=2, type=int, default=(4096, 4096))
    parser.add_argument("--radius", type=int, default=192)
    args = parser.parse_args(argv)
    java = args.java.resolve(strict=True) if args.java else java_executable()
    if args.scenario == "vertical":
        if any(
            (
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
                args.sprint,
                args.probe != LIBS / "takt-benchmark-probe.jar",
            )
        ):
            parser.error(
                "Vertical scans require the fixed reference pack, class pair and paced ticks"
            )
        fixture = fixture_path(args.fixture)
        output = result_path(args.output or "vertical")
        rate = 20 if args.sprint is False else vertical.SCAN_TPS
        print(
            f"{fixture}  current setY setY current  {rate} TPS  {schedule.WARMUP_TICKS} + {schedule.MEASUREMENT_TICKS} ticks  4 JVMs"
        )
        if not args.plan:
            vertical.run(fixture, output, java, args.cpus, rate=rate)
            vertical.report(output)
        return 0
    jobs = plan(args, java)
    if args.plan:
        return 0
    runner.run(jobs[0], *jobs[1:])
    for job in jobs:
        if report(job.output, java.with_name("jfr" + java.suffix) if job.jfr else None):
            return 1
    return 0
