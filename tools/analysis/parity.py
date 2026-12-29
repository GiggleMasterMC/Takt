"""Compare TNT probe evidence in capture order, independent of timing"""

import json
from pathlib import Path
import re
from typing import cast
from struct import Struct


# Preserve raw Java float/double bits, including signed zero
HIT = Struct(">qq4si24s24s")
# The fourth int in push.bin is a JVM-local entity ID offset
PUSH = Struct(">iii4x24s24s")


def _compare_trace(
    name: str,
    record: Struct,
    fields: tuple[str, ...],
    reference: bytes,
    candidate: bytes,
    expected: int,
) -> None:
    for side, data in (("reference", reference), ("candidate", candidate)):
        count, trailing = divmod(len(data), record.size)
        if trailing or count != expected:
            raise ValueError(
                f"{side} expected {expected} {name} records, got {count} and {trailing} trailing bytes"
            )
    rows = zip(
        record.iter_unpack(reference), record.iter_unpack(candidate), strict=True
    )
    for index, (left, right) in enumerate(rows, start=1):
        if left != right:
            for field, a, b in zip(fields, left, right, strict=True):
                if a != b:
                    raise ValueError(
                        f"{name} {index} differs in {field}: {a!r} != {b!r}"
                    )


def compare_hits(reference: bytes, candidate: bytes, expected_hits: int) -> None:
    """Compare hits*.bin from BlockProbe, which omits primed TNT targets"""
    _compare_trace(
        "hit",
        HIT,
        ("explosion", "target", "damage", "success", "impulse", "velocity"),
        reference,
        candidate,
        expected_hits,
    )


def compare_pushes(reference: bytes, candidate: bytes, expected_pushes: int) -> None:
    """Compare all Bore targets, impulses and resulting velocities in push.bin"""
    _compare_trace(
        "push",
        PUSH,
        ("explosion", "source", "target", "impulse", "velocity"),
        reference,
        candidate,
        expected_pushes,
    )


BORE_FIELDS = (
    "launch",
    "explosions",
    "pushes",
    "hits",
    "success",
    "damage",
    "tntDmg",
    "blocks",
    "world",
    "stacks",
    "items",
    "drops",
)


def _bore_result(line: str) -> dict[str, int]:
    if line.count("BORE_RESULT ") != 1:
        raise ValueError("Expected one BORE_RESULT line")
    values: dict[str, int] = {}
    # Saved console excerpts can contain multiple quoted messages on one line
    result = line.partition("BORE_RESULT ")[2].partition("'")[0]
    for key, value in re.findall(r"(\w+)=(-?\d+)(?=\s|$)", result):
        if key in values:
            raise ValueError(f"Duplicate BORE_RESULT field: {key}")
        values[key] = int(value)
    for key in (*BORE_FIELDS, "first", "last"):
        if key not in values:
            raise ValueError(f"Missing BORE_RESULT field: {key}")
    if values["first"] != values["last"] or values["explosions"] < 1:
        raise ValueError("Expected one non-empty TNT burst in a single tick")
    return values


def compare_bore(reference: str, candidate: str) -> None:
    """Check burst counts and ordered damage, block and drop hashes

    The knock hash includes JVM-local entity IDs. Use compare_pushes for impulses
    """
    before = _bore_result(reference)
    after = _bore_result(candidate)
    for field in BORE_FIELDS:
        if before[field] != after[field]:
            raise ValueError(f"Different {field}: {before[field]} != {after[field]}")


# Only deterministic fields participate in the comparison. CSVs hold the per-run diagnostics
EXPECTED: dict[str, dict[str, int | None]] = {
    "tnt": {
        "explosions": 2,
        "hits": 4,
        "pushes": 6,
        "success": 4,
        "damage": None,
        "tntDmg": 0,
        "blocks": 10,
        "world": None,
        "items": 10,
        "stacks": None,
        "drops": None,
        "rng": None,
    },
    "tnt-carpet": {
        "calls": 6,
        "packets": 3,
        "blocks": None,
        "order": None,
        "packetBlocks": None,
        "normalFar": None,
        "normalNear": None,
        "fixedFar": None,
        "fixedNear": None,
        "protectedFar": None,
        "protectedNear": None,
    },
    "pistons": {"pushes": 12000, "free": None, "wall": None},
    "path": {
        "missing": 2,
        "partial": 3,
        "reached": 18,
        "nodes": 1029,
        "routeHash": None,
    },
    "donjon": {
        "pieces": 14867,
        "queries": 59734,
        "hits": 34018,
        "orderedHash": 2974228376923629885,
    },
    "cold-access": {
        "chunks": 6,
        "structureLookups": 12,
        "fullLookups": 6,
        "orderedHash": None,
    },
    "inventory": {"changes": 8, "awards": None, "order": None},
    "save-phase": {"saves": 4, "checkedSlots": 205},
    "tracking": {"staged": 597199, "handled": 368001, "survivors": 2501},
}


def observations(name: str, directory: Path) -> dict[str, int]:
    expected = EXPECTED[name]
    path = directory / "taktbench-replay.json"
    values: object = json.loads(path.read_text(encoding="utf-8"))
    if (
        not isinstance(values, dict)
        or set(cast(dict[str, object], values)) != expected.keys()
    ):
        raise ValueError(f"{path}: expected {', '.join(expected)}")
    counters = cast(dict[str, int], values)
    for key, value in counters.items():
        wanted = expected[key]
        if type(value) is not int or (wanted is not None and value != wanted):
            raise ValueError(f"{path}: unexpected {key}={value!r}")
    if name == "tnt" and not 0 < counters["stacks"] <= counters["items"]:
        raise ValueError(f"{path}: invalid drop count")
    if name == "tnt-carpet":
        if not 0 < counters["packetBlocks"] * 2 == counters["blocks"]:
            raise ValueError(f"{path}: unexpected Carpet packet block count")
        for mode in ("normal", "fixed", "protected"):
            if counters[mode + "Far"] != counters[mode + "Near"]:
                raise ValueError(f"{path}: player distance changed {mode} RNG")
    if name == "inventory" and counters["awards"] not in (4, 12):
        raise ValueError(f"{path}: invalid advancement count")
    return counters


def compare_replay(name: str, reference: Path, candidate: Path) -> dict[str, int]:
    before = observations(name, reference)
    after = observations(name, candidate)
    for key, value in before.items():
        if after[key] != value:
            raise ValueError(f"{name}: different {key}: {value} != {after[key]}")
    if name == "tnt":
        for key, compare in (("hits", compare_hits), ("pushes", compare_pushes)):
            file = f"taktbench-{key}.bin"
            compare(
                (reference / file).read_bytes(),
                (candidate / file).read_bytes(),
                before[key],
            )
    return before


def interrupted_bursts(
    path: Path, measured_ticks: int, labels: tuple[str, ...]
) -> set[str]:
    """The wave report stays usable when a later burst exhausts the command chain"""
    interrupted: set[str] = set()
    waves_complete = False
    burst = iter(labels)
    current = "burst setup"
    with path.open(encoding="utf-8", errors="replace") as log:
        for line in log:
            if f"TAKT_BENCH_DONE ticks={measured_ticks} " in line:
                waves_complete = True
            elif "TAKT_BURST_READY" in line:
                current = next(burst, "extra burst")
            elif "Command execution stopped due to limit" in line:
                if not waves_complete:
                    raise ValueError(
                        f"Command limit reached before waves finished: {path}"
                    )
                interrupted.add(current)
    return interrupted
