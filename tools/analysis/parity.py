"""Compare TNT probe evidence in capture order, independent of timing"""

import re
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
