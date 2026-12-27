"""Exercise the Java TNT probes' wire formats without launching Minecraft"""

import re
from struct import pack
import unittest

from tools.analysis.parity import compare_bore, compare_hits, compare_pushes


# First timed run recorded in the TNT bore audit
BURST = (
    "BORE_RESULT lazy=9692 launch=1201 explosions=1200 first=101 last=101 "
    "pushes=379493 knock=-93083090464641859 hits=567 success=9 "
    "damage=-6933774364340806136 tntDmg=0 blocks=9 world=8170985794380464679 "
    "stacks=1 items=9 drops=174768785139841 seen=379493 blast=10282490800"
)


def hit(target: int, damage: float = 3.0, success: int = 1) -> bytes:
    return pack(">qqfi6d", 1, target, damage, success, 0.1, 0, 0, 0.2, 0, 0)


def push(runtime_offset: int, impulse: float = 0.1, velocity: float = 0.2) -> bytes:
    return pack(">iiii6d", 1, 12, 34, runtime_offset, impulse, 0, 0, velocity, 0, 0)


class ParityTests(unittest.TestCase):
    def test_record_order_and_omissions(self) -> None:
        first, second = hit(9), hit(12)
        reference = first + second
        compare_hits(reference, reference, 2)
        with self.assertRaisesRegex(ValueError, "hit 1 differs in target"):
            compare_hits(reference, second + first, 2)
        with self.assertRaisesRegex(ValueError, "expected 2 hit records"):
            compare_hits(reference, first, 2)
        with self.assertRaisesRegex(ValueError, "trailing bytes"):
            compare_hits(reference, reference[:-1], 2)
        with self.assertRaisesRegex(ValueError, "reference expected"):
            compare_hits(first, first, 2)

    def test_damage_and_outcome(self) -> None:
        with self.assertRaisesRegex(ValueError, "damage"):
            compare_hits(hit(9), hit(9, damage=3.5), 1)
        with self.assertRaisesRegex(ValueError, "success"):
            compare_hits(hit(9), hit(9, success=0), 1)

    def test_pushes_ignore_only_the_runtime_id(self) -> None:
        compare_pushes(push(7), push(8), 1)
        with self.assertRaisesRegex(ValueError, "impulse"):
            compare_pushes(push(7), push(8, impulse=0.11), 1)
        with self.assertRaisesRegex(ValueError, "velocity"):
            compare_pushes(push(7, velocity=0.0), push(8, velocity=-0.0), 1)

    def test_burst_counts_and_ordered_hashes(self) -> None:
        compare_bore(BURST, BURST.replace("seen=379493", "seen=1767"))
        for field in ("hits", "items", "stacks", "blocks", "world", "drops", "damage"):
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, field):
                compare_bore(BURST, re.sub(rf"{field}=-?\d+", f"{field}=0", BURST))

    def test_incomplete_or_split_burst(self) -> None:
        with self.assertRaisesRegex(ValueError, "Missing.*items"):
            compare_bore(BURST, BURST.replace("items=9", ""))
        with self.assertRaisesRegex(ValueError, "Duplicate.*items"):
            compare_bore(BURST, BURST + " items=9")
        with self.assertRaisesRegex(ValueError, "single tick"):
            compare_bore(BURST, BURST.replace("last=101", "last=102"))
