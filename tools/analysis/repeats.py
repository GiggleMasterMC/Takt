"""Compare repeat runs of the same build before interpreting A vs B"""

import csv
from pathlib import Path
from statistics import median


DRIFT_RATIO = 1.20
PEAK_RATIO = 2.0


def print_repeats(runs: list[tuple[str, dict[str, float]]], *, control: bool) -> None:
    if control:
        print("Single-variant control, runs 1 to 4 (ms)")
        for key in runs[0][1]:
            values = [times[key] for _, times in runs]
            low, high = min(values), max(values)
            spread = f"{high / low - 1:.1%}" if low else "n/a"
            print(
                f"  {key}: "
                + " / ".join(f"{n:.3f}" for n in values)
                + f" (spread {spread})"
            )
            threshold = PEAK_RATIO if key == "max" else DRIFT_RATIO
            if high > low and high >= low * threshold:
                print(f"  WARNING: #{values.index(high) + 1} highest on {key}")
        return
    for i in (0, 1):
        first, before = runs[i]
        second, after = runs[3 - i]
        print(repeat_summary(f"#{i + 1} {first}", f"#{4 - i} {second}", before, after))


def wave_samples(path: Path, nanos: list[int], waves: int) -> dict[str, list[int]]:
    phases: dict[str, list[int]] = {"blast": [], "setup": [], "other": []}
    with path.open(newline="", encoding="utf-8") as source:
        rows = csv.DictReader(source)
        if not {"index", "spawned", "blasts"}.issubset(rows.fieldnames or ()):
            raise ValueError("Missing wave probe columns")
        for i, (row, duration) in enumerate(zip(rows, nanos, strict=True)):
            index, spawned, blasts = (
                int(row[k] or "-1") for k in ("index", "spawned", "blasts")
            )
            if index != i or min(spawned, blasts) < 0 or (spawned and blasts):
                raise ValueError(f"Invalid wave sample at index {i}")
            phase = "blast" if blasts else "setup" if spawned else "other"
            phases[phase].append(duration)
    if not (
        len(phases["blast"]) == len(phases["setup"]) == waves > 0 and phases["other"]
    ):
        raise ValueError("Wave samples do not match measured waves")
    return phases


def window_summary(label: str, warm: list[int], measured: list[int]) -> str:
    half = len(measured) // 2
    if not half or len(warm) < half:
        raise ValueError(f"Too few {label} samples for warm-up comparison")
    tail = median(warm[-half:]) / 1e6
    start = median(measured[:half]) / 1e6
    end = median(measured[-half:]) / 1e6
    change = f"{end / start - 1:+.1%}" if start else "n/a"
    return f"{label} p50 (warm tail / first half / last half): {tail:.3f} / {start:.3f} / {end:.3f} ms ({change})"


def repeat_summary(
    first: str, second: str, before: dict[str, float], after: dict[str, float]
) -> str:
    """Use a symmetric warning threshold and a signed change relative to the first run"""
    fields: list[str] = []
    warnings: dict[str, list[str]] = {}
    for metric, a in before.items():
        b = after[metric]
        delta = f"{b / a - 1:+.1%}" if a else "n/a"
        fields.append(f"{metric} {a:.3f} -> {b:.3f} ms ({delta})")
        threshold = PEAK_RATIO if metric == "max" else DRIFT_RATIO
        if a != b and max(a, b) >= min(a, b) * threshold:
            warnings.setdefault(first if a > b else second, []).append(metric)
    lines = [f"Repeat {first} -> {second}", *("  " + field for field in fields)]
    for run, metrics in warnings.items():
        lines.append(f"  WARNING: {run} higher on {', '.join(metrics)}")
    return "\n".join(lines)
