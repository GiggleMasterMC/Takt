"""Validate fixed-order scan outputs against the saved reference before comparing timings"""

from collections.abc import Mapping
import json
from pathlib import Path

from tools.analysis.report import (
    MIXED_COLUMNS,
    as_list,
    as_object,
    compilation_summary,
    host_summary,
    read_json,
    read_metrics,
    read_tick_times,
    tick_start_summary,
    timing_stats,
)
from tools.analysis.repeats import print_repeats
from tools.benchmark.inputs import digest
from tools.benchmark.metrics import Role, parse_metrics
from tools.benchmark.schedule import MEASUREMENT_TICKS, WARMUP_TICKS, Order


EXPECTED_SCANS = 1_565_912
EXPECTED_HITS = 9_667
EXPECTED_DRAWS = 6_673_506


def validate_scans(
    run: Path, reference: Mapping[str, object]
) -> dict[str, int | float]:
    """Check structure loads, placements, RNG and block hashes before reading worker time"""
    # A failed template outside the hashed region can leave every scan unchanged
    with (run / "bench-console.log").open(encoding="utf-8", errors="replace") as log:
        for line in log:
            if "Couldn't load structure " in line:
                raise ValueError(f"{run.name}: {line.strip()}")
    for name in ("ordered.txt", "states.txt"):
        if digest(run / name) != reference.get(name):
            raise ValueError(f"Different vertical scan results in {run / name}")
    ordered = [
        tuple(map(int, row.split()))
        for row in (run / "ordered.txt").read_text(encoding="utf-8").splitlines()
    ]
    blocks = [
        tuple(map(int, row.split()))
        for row in (run / "states.txt").read_text(encoding="utf-8").splitlines()
    ]
    if any(len(row) != 7 or min(row[2], row[3], row[5]) < 0 for row in ordered):
        raise ValueError(f"Malformed ordered.txt in {run}")
    totals = tuple(sum(row[index] for row in ordered) for index in (2, 3, 5))
    if (
        len(blocks) != 44
        or any(len(row) != 3 for row in blocks)
        or len(ordered) != 72
        or totals != (EXPECTED_SCANS, EXPECTED_HITS, EXPECTED_DRAWS)
    ):
        raise ValueError(f"Incorrect fixed-order workload in {run}: {totals}")
    counts = [
        tuple(map(int, row.split()[:6]))
        for row in (run / "counts.txt").read_text(encoding="utf-8").splitlines()
    ]
    if (
        any(len(row) != 6 or min(row) < 0 for row in counts)
        or sum(row[0] for row in counts) != EXPECTED_SCANS
        or sum(row[4] for row in counts) != EXPECTED_HITS
    ):
        raise ValueError(f"Scan counters differ in {run}")
    return {
        "scans": totals[0],
        "placements": totals[1],
        "draws": totals[2],
        "workerMs": sum(row[5] for row in counts) / 1e6,
    }


def summarize(run: Path, reference: Mapping[str, object]) -> dict[str, object]:
    work = validate_scans(run, reference)
    warmup = read_metrics(run / "taktbench-warmup-metrics.json", WARMUP_TICKS)
    warmup_ticks = read_tick_times(run / "taktbench-warmup-ticks.csv", WARMUP_TICKS)
    metrics = read_metrics(run / "taktbench-metrics.json", MEASUREMENT_TICKS)
    ticks = read_tick_times(run / "taktbench-ticks.csv", MEASUREMENT_TICKS)
    if warmup.window[1] > metrics.window[0] or warmup_ticks[-1].tick >= ticks[0].tick:
        raise ValueError(f"Overlapping warm-up and measurement in {run}")
    times = timing_stats([tick.nanos for tick in ticks])
    values = tuple(t / 1e6 for t in times) + metrics.values
    return {
        "run": run.name,
        **work,
        "wallMs": metrics.wall_nanos / 1e6,
        "worstTick": max(ticks, key=lambda tick: tick.nanos).tick,
        "tickStarts": tick_start_summary(ticks),
        **dict(zip(MIXED_COLUMNS, values, strict=True)),
    }


def report(output: Path) -> None:
    manifest = read_json(output / "manifest.json")
    schedule = as_list(manifest.get("schedule"), "schedule")
    if (
        schedule not in [list(order.sequence("current", "setY")) for order in Order]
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
    if manifest.get("targetTps") not in (20, 200):
        raise ValueError("Invalid vertical scan tick rate")
    reference = as_object(manifest.get("inputs"), "inputs")
    metrics = parse_metrics(manifest.get("metrics"))
    keys = {key for metric in metrics for key in metric.keys}
    work = {metric.name for metric in metrics if metric.role == Role.WORK}
    for name, row in zip(expected, rows, strict=True):
        measured = summarize(output / name, reference)
        fields = measured.keys() - {"run", "tickStarts", "worstTick", *MIXED_COLUMNS}
        if measured != row or keys != fields:
            raise ValueError(f"Incorrect vertical scan metrics for {name}")
        if any(row[key] != rows[0][key] for key in work):
            raise ValueError(f"Different vertical scan work for {name}")
    print("  ".join(f"{rows[0][m.name]} {m.unit}" for m in metrics if m.name in work))
    for row in rows:
        print(
            f"{row['run']}  worker ms={row['workerMs']}  wall ms={row['wallMs']}  worst tick={row['worstTick']}"
        )
        print("  " + " | ".join(f"{key}={row[key]}" for key in MIXED_COLUMNS))
        directory = output / str(row["run"])
        host = directory / "taktbench-host.json"
        if host.is_file():
            print("  " + host_summary(host))
        measured = read_metrics(directory / "taktbench-metrics.json", MEASUREMENT_TICKS)
        if measured.jit_interval:
            warm = read_metrics(
                directory / "taktbench-warmup-metrics.json", WARMUP_TICKS
            )
            print("  " + compilation_summary(warm, measured))
    print_repeats(
        [(str(row["run"]), repeat_times(row)) for row in rows],
        control=schedule[0] == schedule[1],
    )


def repeat_times(row: dict[str, object]) -> dict[str, float]:
    return {
        key.removesuffix(" ms").removesuffix("Ms"): value
        for key in ("wallMs", "workerMs", "p50 ms", "p99 ms", "max ms")
        if isinstance(value := row[key], (float, int))
    }
