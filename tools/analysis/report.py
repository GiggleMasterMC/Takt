"""Summarize measured ticks, work counters and optional JFR data for a benchmark directory"""

# pyright: strict

from __future__ import annotations

import csv
from dataclasses import dataclass
from itertools import pairwise
import json
from math import ceil
from pathlib import Path
import re
from statistics import median
import subprocess
import sys
from typing import cast

from tools.analysis.parity import compare_replay
from tools.analysis.jfr import jfr_summary
from tools.benchmark.schedule import MEASUREMENT_TICKS, WARMUP_TICKS, orders
from tools.benchmark.scenarios import tnt
from tools.benchmark.scenarios.stress import (
    COUNTERS,
    catalog,
    scenario_names,
    validate_stress_counts,
)
from tools.benchmark.scenarios.workload import STATS
from tools.variant import validate_name


COMPLETE = "taktbench-complete"
RUN_NAME = re.compile(r"([0-9]+)-([0-9]+)-([A-Za-z0-9_-]+)")
MIXED_COLUMNS = (
    "p50 ms",
    "p95 ms",
    "p99 ms",
    "max ms",
    "process CPU ms/tick",
    "server B/tick",
    "process B/tick",
    "GC count",
    "GC counter ms",
    "server CPU ms/tick",
)
WORLDGEN_COLUMNS = ("chunks", "wall s", "chunks/s")
LONG_INTERVAL_NANOS = 100_000_000


@dataclass(frozen=True)
class RunPath:
    path: Path
    variant: str


@dataclass(frozen=True)
class TickSample:
    nanos: int
    start_epoch_nanos: int
    tick: int
    movement_adds: int = 0
    queue_peak: int = 0
    queue_growths: int = 0


@dataclass(frozen=True)
class Measurement:
    run: RunPath
    values: tuple[float | None, ...]
    workload: dict[str, int]
    context: str
    epoch_window: tuple[int, int] | None = None
    slow_ticks: tuple[TickSample, ...] = ()
    movement: tuple[str, ...] = ()
    tick_starts: str = ""


def as_object(value: object, label: str) -> dict[str, object]:
    if not isinstance(value, dict):
        raise ValueError(f"{label} must be a JSON object")
    return cast(dict[str, object], value)


def as_list(value: object, label: str) -> list[object]:
    if not isinstance(value, list):
        raise ValueError(f"{label} must be a JSON array")
    return cast(list[object], value)


def read_json(path: Path) -> dict[str, object]:
    with path.open(encoding="utf-8") as source:
        return as_object(json.load(source), path.name)


def integer(value: object, label: str, minimum: int = 0) -> int:
    if isinstance(value, bool) or not isinstance(value, int) or value < minimum:
        raise ValueError(f"{label} must be an integer >= {minimum}")
    return value


def require_digest(value: object, label: str) -> None:
    if not isinstance(value, str) or not re.fullmatch(r"[a-f0-9]{64}", value):
        raise ValueError(f"Missing or invalid SHA-256 for {label}")


def planned_runs(
    results: Path, manifest: dict[str, object]
) -> tuple[list[RunPath], list[str]]:
    variants = as_object(manifest.get("variants"), "variants")
    if len(variants) != 2:
        raise ValueError("A comparison needs exactly two variants")
    baseline, candidate = variants
    validate_name(baseline)
    validate_name(candidate)
    if baseline.casefold() == candidate.casefold():
        raise ValueError("Variant labels must be unique ignoring case")
    configs = as_object(manifest.get("variantConfigs"), "variantConfigs")
    for name, digest in variants.items():
        if digest is not None:
            require_digest(digest, name)
    for name, digest in configs.items():
        if variants.get(name) is None:
            raise ValueError(f"Config without a Takt build: {name}")
        require_digest(digest, f"{name} config")
    same_config = configs.get(baseline) == configs.get(candidate)
    if variants[baseline] == variants[candidate] and same_config:
        raise ValueError("Both variants have identical builds and configs")
    schedule = orders(baseline, candidate)
    if manifest.get("orders") != [list(pair) for pair in schedule]:
        raise ValueError("Expected A/B then B/A in baseline and candidate order")
    if manifest.get("workload") != "worldgen":
        require_digest(manifest.get("probe"), "benchmark probe")
        warmup = integer(manifest.get("warmupTicks"), "warmupTicks")
        measured = integer(manifest.get("measureTicks"), "measureTicks")
        if warmup != WARMUP_TICKS or measured != MEASUREMENT_TICKS:
            raise ValueError(
                f"Expected {WARMUP_TICKS} warm-up ticks and {MEASUREMENT_TICKS} measured ticks"
            )
    runs = [
        RunPath(results / f"{number:02d}-{position:02d}-{name}", name)
        for number, pair in enumerate(schedule, start=1)
        for position, name in enumerate(pair, start=1)
    ]
    expected = {run.path.name for run in runs}
    unexpected = sorted(
        path.name
        for path in results.iterdir()
        if path.is_dir() and RUN_NAME.fullmatch(path.name) and path.name not in expected
    )
    return runs, [
        f"{name}: run directory not listed in manifest order" for name in unexpected
    ]


def action_counts(value: object, label: str) -> dict[str, int]:
    return {key: integer(count, key) for key, count in as_object(value, label).items()}


def read_actions(
    path: Path, scenario: str | None, ticks: int, warmup: int, sprint: bool
) -> dict[str, int]:
    counts = read_json(path)
    before = action_counts(counts.get("before"), "before")
    after = action_counts(counts.get("after"), "after")
    recorded = as_object(counts.get("delta"), "delta")
    if not before or before.keys() != after.keys():
        raise ValueError("Work counters changed during measurement")
    # Snapshots can decrease. Only cumulative counters have to advance
    delta = {key: after[key] - before[key] for key in before}
    if delta != recorded or any(type(value) is not int for value in recorded.values()):
        raise ValueError(
            "Work counters are missing or do not match the recorded before/after counts"
        )
    if scenario:
        initial = action_counts(counts.get("initial"), "initial")
        validate_stress_counts(scenario, initial, before, after, ticks, warmup, sprint)
        if scenario == "tnt":
            explosions = action_counts(counts.get("explosions"), "explosions")
            tnt.validate_interval(warmup, ticks, sprint)
            tnt.validate_waves(before, warmup, explosions["warmup"])
            tnt.validate_waves(delta, ticks, explosions["measurement"])
            for label in tnt.BURSTS:
                tnt.validate_burst(label, explosions[label])
        definition = catalog().get(scenario)
        counters = definition.counters if definition else COUNTERS
        work: dict[str, int] = {}
        for label, snapshot in (("start", before), ("end", after)):
            work.update(
                {
                    f"{label}_{key}": value
                    for key, value in snapshot.items()
                    if key not in counters
                }
            )
            if "item_units" in snapshot:
                work[f"{label}_merged_units"] = (
                    snapshot["item_units"] - snapshot["dropped_items"]
                )
                work[f"{label}_lost_units"] = (
                    initial["item_units"] - snapshot["item_units"]
                )
        work.update({key: value for key, value in delta.items() if key in counters})
        return work
    expected = {f"{name}_{label}" for (name, _), label in STATS.items()}
    if delta.keys() != expected or any(value <= 0 for value in delta.values()):
        raise ValueError(f"Workload actions missing or stalled: {delta}")
    return delta


def read_tick_times(
    path: Path, expected_ticks: int, movement_queue: bool = False
) -> list[TickSample]:
    samples: list[TickSample] = []
    previous_tick: int | None = None
    with path.open(newline="", encoding="utf-8") as source:
        rows = csv.reader(source)
        header = next(rows, None)
        expected = ["tick", "nanos", "startEpochNanos"]
        if movement_queue:
            expected.extend(("movementAdds", "queuePeak", "queueGrowths"))
        if header != expected:
            raise ValueError(f"Expected CSV header {expected}, got {header}")
        for row in rows:
            if len(row) != len(expected):
                raise ValueError("Tick sample has the wrong number of fields")
            tick, nanos = map(int, row[:2])
            if nanos < 0 or (previous_tick is not None and tick != previous_tick + 1):
                raise ValueError("Invalid tick duration or discontinuous tick numbers")
            previous_tick = tick
            sample = TickSample(nanos, int(row[2]), tick, *map(int, row[3:]))
            if not (
                0 <= sample.queue_growths <= sample.movement_adds
                and 0 <= sample.queue_peak <= 100
                and bool(sample.queue_peak) == bool(sample.movement_adds)
            ):
                raise ValueError(f"Invalid movement counts at tick {tick}")
            samples.append(sample)
    if len(samples) != expected_ticks:
        raise ValueError(f"Expected {expected_ticks} tick samples, got {len(samples)}")
    return samples


def timing_stats(nanos: list[int]) -> tuple[float, int, int, int]:
    ordered = sorted(nanos)
    count = len(ordered)
    return (
        median(ordered),
        ordered[ceil(count * 0.95) - 1],
        ordered[ceil(count * 0.99) - 1],
        ordered[-1],
    )


def tick_start_summary(samples: list[TickSample]) -> str:
    gaps: list[int] = []
    for current, following in pairwise(samples):
        gap = following.start_epoch_nanos - current.start_epoch_nanos
        if gap <= 0:
            raise ValueError(f"Tick start did not advance at tick {following.tick}")
        gaps.append(gap)
    if not gaps:
        return "Tick starts: no intervals"

    p50, p95, p99, longest = timing_stats(gaps)
    start = samples[gaps.index(longest)]
    long_intervals = sum(gap >= LONG_INTERVAL_NANOS for gap in gaps)
    return (
        f"Tick starts: {len(gaps)} intervals, p50 {p50 / 1e6:.2f} ms, "
        f"p95 {p95 / 1e6:.2f} ms, p99 {p99 / 1e6:.2f} ms, "
        f"max {longest / 1e6:.2f} ms (ticks {start.tick} -> {start.tick + 1}, "
        f"first tick {start.nanos / 1e6:.2f} ms), "
        f"{long_intervals} at least {LONG_INTERVAL_NANOS / 1e6:g} ms"
    )


def movement_summary(label: str, samples: list[TickSample]) -> str:
    _, _, threshold, _ = timing_stats([sample.nanos for sample in samples])
    additions = sum(sample.movement_adds for sample in samples)
    peak = max(sample.queue_peak for sample in samples)
    growths = sum(sample.queue_growths for sample in samples)
    slow_growths = sum(s.queue_growths for s in samples if s.nanos >= threshold)
    return (
        f"Movement {label}: {additions} adds, peak {peak}, {growths} growths, "
        f"{slow_growths} at or above p99, longest tick {max(samples, key=lambda s: s.nanos).tick}"
    )


def sample_window(metrics: dict[str, object]) -> tuple[int, int]:
    start = metrics.get("startEpochMillis")
    end = metrics.get("endEpochMillis")
    first = integer(start, "startEpochMillis")
    return first, integer(end, "endEpochMillis", minimum=first)


@dataclass(frozen=True)
class ProbeMetrics:
    wall_nanos: int
    window: tuple[int, int]
    values: tuple[float | None, ...]


def read_metrics(path: Path, expected_ticks: int) -> ProbeMetrics:
    metrics = read_json(path)
    ticks = integer(metrics.get("ticks"), "ticks", minimum=1)
    if ticks != expected_ticks:
        raise ValueError(
            f"{path.name} recorded {ticks} ticks, expected {expected_ticks}"
        )
    values: list[float | None] = []
    for key, units in (
        ("processCpuNanos", 1e6),
        ("serverAllocatedBytes", 1),
        ("processAllocatedBytes", 1),
    ):
        amount = integer(metrics.get(key), key, minimum=-1)
        values.append(amount / ticks / units if amount >= 0 else None)
    for key in ("gcCollections", "gcMillis"):
        values.append(float(integer(metrics.get(key), key)))
    server_cpu = integer(metrics.get("serverCpuNanos"), "serverCpuNanos", minimum=-1)
    values.append(server_cpu / ticks / 1e6 if server_cpu >= 0 else None)
    wall = integer(metrics.get("wallNanos"), "wallNanos", minimum=1)
    return ProbeMetrics(wall, sample_window(metrics), tuple(values))


def tick_measurement(
    run: RunPath, manifest: dict[str, object], scenario: str | None
) -> Measurement:
    ticks = integer(manifest.get("measureTicks"), "measureTicks", minimum=1)
    warmup = integer(manifest.get("warmupTicks"), "warmupTicks", minimum=1)
    movement_queue = manifest.get("movementQueue") is True
    actions = read_actions(
        run.path / "taktbench-workload.json",
        scenario,
        ticks,
        warmup,
        manifest.get("sprint") is True,
    )
    if scenario == "tnt":
        for label in tnt.BURSTS:
            read_metrics(run.path / f"{label}-metrics.json", 1)
            read_tick_times(run.path / f"{label}-ticks.csv", 1, movement_queue)
    metrics = read_metrics(run.path / "taktbench-metrics.json", ticks)
    wall = metrics.wall_nanos
    samples = read_tick_times(run.path / "taktbench-ticks.csv", ticks, movement_queue)
    times = timing_stats([sample.nanos for sample in samples])
    slow = tuple(sample for sample in samples if sample.nanos >= times[2])
    movement: tuple[str, ...] = ()
    if movement_queue:
        warmup_samples = read_tick_times(
            run.path / "taktbench-warmup-ticks.csv",
            warmup,
            movement_queue=True,
        )
        movement = (
            movement_summary("warm-up", warmup_samples),
            movement_summary("measurement", samples),
        )
    return Measurement(
        run,
        tuple(time / 1e6 for time in times) + metrics.values,
        actions,
        f"{ticks} ticks in {wall / 1e9:.2f} s, {ticks * 1e9 / wall:.2f} TPS",
        metrics.window,
        slow,
        movement,
        tick_start_summary(samples),
    )


def worldgen_measurement(run: RunPath) -> Measurement:
    metrics = read_json(run.path / "taktbench-worldgen.json")
    chunks = integer(metrics.get("processedChunks"), "processedChunks", minimum=1)
    wall = integer(metrics.get("wallNanos"), "wallNanos", minimum=1) / 1e9
    radius = integer(metrics.get("radius"), "radius", minimum=1)
    center = as_list(metrics.get("center"), "center")
    dimension = metrics.get("dimension")
    if not isinstance(dimension, str) or len(center) != 2:
        raise ValueError("Missing worldgen dimension or center")
    if not all(
        isinstance(coordinate, int) and not isinstance(coordinate, bool)
        for coordinate in center
    ):
        raise ValueError("Worldgen center needs two integer coordinates")
    context = f"{dimension} center={center[0]},{center[1]} radius={radius}"
    return Measurement(
        run, (float(chunks), wall, chunks / wall), {"processedChunks": chunks}, context
    )


def print_values(columns: tuple[str, ...], values: tuple[float | None, ...]) -> None:
    fields = [
        f"{name}={value:,.2f}" if value is not None else f"{name}=n/a"
        for name, value in zip(columns, values, strict=True)
    ]
    print("  " + " | ".join(fields))


def work_issues(measurements: list[Measurement], scenario: str | None) -> list[str]:
    varying = (
        ("start_moving_items", "end_moving_items") if scenario == "moving-drops" else ()
    )
    issues: list[str] = []
    for key in sorted({key for entry in measurements for key in entry.workload}):
        counts = {entry.workload.get(key) for entry in measurements}
        if len(counts) == 1 or (key in varying and None not in counts):
            continue
        observed = ", ".join(
            f"{entry.run.path.name}={entry.workload.get(key, 'missing')}"
            for entry in measurements
        )
        issues.append(f"Different work for {key}: {observed}")
    return issues


def column_median(column: tuple[float | None, ...]) -> float | None:
    measured = [value for value in column if value is not None]
    return median(measured) if len(measured) == len(column) else None


def read_measurement(
    run: RunPath, manifest: dict[str, object], scenario: str | None
) -> Measurement:
    if manifest.get("jfr") and not (run.path / "taktbench.jfr").stat().st_size:
        raise ValueError("Empty JFR recording")
    if manifest["workload"] == "worldgen":
        return worldgen_measurement(run)
    return tick_measurement(run, manifest, scenario)


def report(results: Path, tool: Path | None) -> int:
    try:
        manifest = read_json(results / "benchmark.json")
        runs, issues = planned_runs(results, manifest)
    except (OSError, ValueError) as error:
        print(f"Invalid comparison: {error}", file=sys.stderr)
        return 1
    workload = manifest.get("workload")
    if workload not in ("mixed", "stress", "worldgen"):
        print(f"Unsupported workload: {workload!r}", file=sys.stderr)
        return 1
    scenario = None
    if workload == "stress":
        name = manifest.get("scenario")
        if not isinstance(name, str) or name not in scenario_names():
            print(f"Unsupported stress scenario: {name!r}", file=sys.stderr)
            return 1
        scenario = name
    if scenario == "tnt":
        try:
            a, b = (results / "parity" / run.variant for run in runs[:2])
            compare_replay("tnt", a, b)
        except (ValueError, OSError) as error:
            print(f"TNT parity failed: {error}", file=sys.stderr)
            return 1
        print("TNT parity passed for two controlled explosions")
    title = f"stress/{scenario}" if scenario else workload
    if manifest.get("sprint") is True:
        title += " sprint"
    print(f"{title} benchmark (A/B then B/A)")
    columns = WORLDGEN_COLUMNS if workload == "worldgen" else MIXED_COLUMNS
    measurements: list[Measurement] = []
    for run in runs:
        try:
            if not (run.path / COMPLETE).is_file():
                raise ValueError("Missing completion marker")
            measurement = read_measurement(run, manifest, scenario)
            if scenario == "tnt":
                interrupted = tnt.interrupted_bursts(
                    run.path / "bench-console.log", MEASUREMENT_TICKS
                )
                if interrupted:
                    print(
                        f"{run.path.name}: command limit reached during {', '.join(sorted(interrupted))} burst(s). "
                        "Discard burst timings. The report covers earlier waves only",
                        file=sys.stderr,
                    )
        except (OSError, ValueError, KeyError, csv.Error) as error:
            issues.append(f"{run.path.name}: {error}")
            continue
        measurements.append(measurement)
        print(f"{run.path.name} ({measurement.context})")
        print_values(columns, measurement.values)
        if measurement.slow_ticks:
            worst = max(measurement.slow_ticks, key=lambda tick: tick.nanos)
            print(f"  Worst tick: {worst.tick} ({worst.nanos / 1e6:.2f} ms)")
        if measurement.tick_starts:
            print(measurement.tick_starts)
        for line in measurement.movement:
            print("  " + line)
        print(
            "  Work: "
            + ", ".join(
                f"{key}={value}" for key, value in sorted(measurement.workload.items())
            )
        )
        if tool is not None and manifest.get("jfr") is not False:
            try:
                print(
                    "  "
                    + jfr_summary(
                        tool,
                        run.path / "taktbench.jfr",
                        measurement.epoch_window,
                        measurement.slow_ticks,
                    )
                )
            except (OSError, ValueError, subprocess.SubprocessError) as error:
                issues.append(f"{run.path.name}: JFR unavailable: {error}")
    if workload == "worldgen" and len({entry.context for entry in measurements}) > 1:
        issues.append(
            "Measured worldgen runs used different dimensions, centers or radii"
        )
    issues.extend(work_issues(measurements, scenario))
    if issues:
        sys.stdout.flush()
        print("\nIncomplete benchmark data:", file=sys.stderr)
        for issue in issues:
            print(f"  {issue}", file=sys.stderr)
    else:
        print("\nPer-variant medians of complete runs")
    for variant in dict.fromkeys(run.variant for run in runs):
        matched = [entry for entry in measurements if entry.run.variant == variant]
        if not matched:
            print(f"{variant}: no complete runs")
            continue
        print(f"{variant}: {len(matched)} run(s)")
        if not issues:
            samples = zip(*(entry.values for entry in matched), strict=True)
            print_values(columns, tuple(map(column_median, samples)))
    return int(bool(issues))
