"""Summarize measured ticks, work counters and optional JFR data for a benchmark directory"""

# pyright: strict

from __future__ import annotations

import argparse
import csv
from dataclasses import dataclass
from datetime import datetime
from itertools import pairwise
import json
from math import ceil
from pathlib import Path
import re
from statistics import median
import subprocess
import sys
from typing import cast

import benchmark_tnt as tnt
from benchmark_stress import COUNTERS, SCENARIOS, validate_stress_counts
from benchmark_workload import STATS


COMPLETE = "taktbench-complete"
RUN_NAME = re.compile(r"([0-9]+)-([0-9]+)-([A-Za-z0-9_-]+)")
JFR_DURATION = re.compile(r"PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?")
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


class Arguments(argparse.Namespace):
    results: Path
    jfr_tool: Path | None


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


def planned_runs(
    results: Path, manifest: dict[str, object], variants: set[str]
) -> tuple[list[RunPath], list[str]]:
    orders = as_list(manifest.get("orders"), "orders")
    runs: list[RunPath] = []
    for round_number, order in enumerate(orders, start=1):
        labels = as_list(order, f"round {round_number}")
        if not all(isinstance(label, str) for label in labels):
            raise ValueError(f"Round {round_number} has a non-string variant label")
        labels = cast(list[str], labels)
        if len(labels) != len(variants) or set(labels) != variants:
            raise ValueError(f"Round {round_number} must list each variant once")
        runs.extend(
            RunPath(results / f"{round_number:02d}-{position:02d}-{variant}", variant)
            for position, variant in enumerate(labels, start=1)
        )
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
        work: dict[str, int] = {}
        for label, snapshot in (("start", before), ("end", after)):
            work.update(
                {
                    f"{label}_{key}": value
                    for key, value in snapshot.items()
                    if key not in COUNTERS
                }
            )
            if "item_units" in snapshot:
                work[f"{label}_merged_units"] = (
                    snapshot["item_units"] - snapshot["dropped_items"]
                )
                work[f"{label}_lost_units"] = (
                    initial["item_units"] - snapshot["item_units"]
                )
        work.update({key: value for key, value in delta.items() if key in COUNTERS})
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


def duration_millis(value: object) -> float:
    match = JFR_DURATION.fullmatch(value) if isinstance(value, str) else None
    if match is None or not any(match.groups()):
        raise ValueError(f"Invalid JFR duration: {value!r}")
    hours, minutes, seconds = (float(part or 0) for part in match.groups())
    return (hours * 3600 + minutes * 60 + seconds) * 1000


def jfr_summary(
    tool: Path,
    path: Path,
    window: tuple[int, int] | None,
    slow_ticks: tuple[TickSample, ...],
) -> str:
    if not path.is_file():
        raise ValueError(f"Missing {path.name}")
    command = (
        str(tool),
        "print",
        "--json",
        "--events",
        "jdk.GCHeapSummary,jdk.GCPhasePause",
        str(path),
    )
    result = subprocess.run(
        command, capture_output=True, check=True, text=True, timeout=60
    )
    bundle = as_object(json.loads(result.stdout), "JFR output")
    recording = as_object(bundle.get("recording"), "JFR recording")
    heap: list[int] = []
    pauses: list[float] = []
    pause_windows: list[tuple[float, float]] = []
    for entry in as_list(recording.get("events"), "JFR events"):
        event = as_object(entry, "JFR event")
        values = as_object(event.get("values"), "JFR values")
        millis = None
        if window is not None:
            timestamp = values.get("startTime")
            if not isinstance(timestamp, str):
                raise ValueError("JFR event is missing its start time")
            instant = datetime.fromisoformat(timestamp)
            if instant.tzinfo is None:
                raise ValueError(f"JFR event has no offset: {timestamp}")
            millis = instant.timestamp() * 1000
            if not window[0] <= millis <= window[1]:
                continue
        if (
            event.get("type") == "jdk.GCHeapSummary"
            and values.get("when") == "After GC"
        ):
            heap.append(integer(values.get("heapUsed"), "JFR heapUsed"))
        if event.get("type") == "jdk.GCPhasePause":
            duration = duration_millis(values.get("duration"))
            pauses.append(duration)
            if millis is not None:
                pause_windows.append((millis, millis + duration))
    scope = (
        "measurement window, by event start"
        if window is not None
        else "recording-wide, no measurement timestamps"
    )
    heap_text = (
        f"{median(heap) / 2**20:.2f} MiB median ({len(heap)} events)"
        if heap
        else "no after-GC samples"
    )
    max_pause = f"{max(pauses):.3f} ms" if pauses else "n/a (no pause events)"
    summary = (
        f"JFR ({scope}) heap after GC: {heap_text}; "
        f"GC pauses: {len(pauses)}, total {sum(pauses):.3f} ms, max {max_pause}"
    )
    if slow_ticks:
        paused = [
            sample
            for sample in slow_ticks
            if any(
                sample.start_epoch_nanos / 1e6 < pause_end
                and (sample.start_epoch_nanos + sample.nanos) / 1e6 > pause_start
                for pause_start, pause_end in pause_windows
            )
        ]
        summary += (
            f" | GC overlap at or above p99: {len(paused)}/{len(slow_ticks)} ticks"
        )
        if any(sample.queue_growths for sample in slow_ticks):
            summary += f" | Growths on overlapping ticks: {sum(s.queue_growths for s in paused)}"
    return summary


def print_values(columns: tuple[str, ...], values: tuple[float | None, ...]) -> None:
    fields = [
        f"{name}={value:,.2f}" if value is not None else f"{name}=n/a"
        for name, value in zip(columns, values, strict=True)
    ]
    print("  " + " | ".join(fields))


def action_report(measurements: list[Measurement]) -> None:
    if len(measurements) < 2:
        print("Work counters: fewer than two complete runs to compare")
        return
    for key in sorted({key for entry in measurements for key in entry.workload}):
        counts = {entry.workload.get(key) for entry in measurements}
        if len(counts) > 1:
            observed = ", ".join(
                str(count)
                for count in sorted(count for count in counts if count is not None)
            )
            print(
                f"Work counter varied: {key} = {observed}{' (missing in some runs)' if None in counts else ''}"
            )
        else:
            print(f"Work counter matched: {key} = {next(iter(counts))}")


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
    manifest = read_json(results / "benchmark.json")
    variants = set(as_object(manifest.get("variants"), "variants"))
    if not variants or any(
        re.fullmatch(r"[A-Za-z0-9_-]+", variant) is None for variant in variants
    ):
        raise ValueError("Expected non-empty benchmark variants with valid labels")
    workload = manifest.get("workload")
    if workload not in ("mixed", "stress", "worldgen"):
        raise ValueError(f"Unsupported workload: {workload!r}")
    scenario = None
    if workload == "stress":
        name = manifest.get("scenario")
        if not isinstance(name, str) or name not in SCENARIOS:
            raise ValueError(f"Unsupported stress scenario: {name!r}")
        scenario = name
    runs, issues = planned_runs(results, manifest, variants)
    if not runs:
        issues.append("No run directories found")
    title = f"stress/{scenario}" if scenario else workload
    if manifest.get("sprint") is True:
        title += " sprint"
    print(f"{title} benchmark (manifest order)")
    columns = WORLDGEN_COLUMNS if workload == "worldgen" else MIXED_COLUMNS
    measurements: list[Measurement] = []
    for run in runs:
        try:
            if not (run.path / COMPLETE).is_file():
                raise ValueError("Missing completion marker")
            measurement = read_measurement(run, manifest, scenario)
        except (OSError, ValueError, KeyError, csv.Error) as error:
            issues.append(f"{run.path.name}: {error}")
            continue
        measurements.append(measurement)
        print(f"{run.path.name} ({measurement.context})")
        print_values(columns, measurement.values)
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
    print("\nPer-variant medians of complete runs")
    for variant in sorted(variants):
        matched = [entry for entry in measurements if entry.run.variant == variant]
        if not matched:
            print(f"{variant}: no complete runs")
            continue
        print(f"{variant}: {len(matched)} run(s)")
        samples = zip(*(entry.values for entry in matched), strict=True)
        print_values(columns, tuple(map(column_median, samples)))
    print()
    action_report(measurements)
    if issues:
        sys.stdout.flush()
        print("\nIncomplete benchmark data:", file=sys.stderr)
        for issue in issues:
            print(f"  {issue}", file=sys.stderr)
    return int(bool(issues))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "results", type=Path, help="directory containing benchmark.json"
    )
    parser.add_argument(
        "--jfr-tool", type=Path, help="path to the JDK 25 jfr executable"
    )
    args = parser.parse_args(namespace=Arguments())
    try:
        return report(args.results, args.jfr_tool)
    except (OSError, ValueError) as error:
        print(f"Could not read benchmark: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
