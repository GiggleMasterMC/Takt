"""Verify the piston datapack and the work accepted by the comparison report"""

import json
from pathlib import Path
import re
from tempfile import TemporaryDirectory
import unittest

from tools.analysis.report import read_actions
from tools.benchmark.scenario import Snapshot
from tools.benchmark.discovery import catalog, tick_scenario
from tools.fixtures.structures import ARENA_FLOOR
from tools.fixtures import pistons
from tools.server.config import LOCAL


def sample(strokes: int) -> dict[str, int]:
    return {"piston_home": 16, "piston_pushes": strokes, "piston_returns": strokes}


class PistonTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))

    def test_load_must_fit_the_forced_chunk(self) -> None:
        for size in (-1, 11):
            with self.assertRaisesRegex(ValueError, "0 to 10"):
                pistons.PistonLayout(sticky_blocks=size)

    def test_pushes_and_returns_check_the_original_lane_order(self) -> None:
        self.assertIn("pistons", catalog())
        pack = self.root / "takt_stress"
        tick_scenario("pistons").write_pack(pack)
        functions = {
            path.stem: path.read_text(encoding="utf-8")
            for path in (pack / "data/takt_stress/function").glob("*.mcfunction")
        }
        self.assertNotIn("tnt", "".join(functions.values()))
        self.assertIn("schedule function takt_stress:push 4t", functions["spawn"])
        self.assertIn("minecraft:redstone_block", functions["push"])
        self.assertIn("schedule function takt_stress:pull 6t", functions["push"])
        self.assertIn("schedule function takt_stress:push 20t", functions["push"])
        self.assertIn("schedule function takt_stress:returned 6t", functions["pull"])
        self.assertIn("function takt_stress:home", functions["returned"])
        self.assertIn("function takt_stress:home", functions["counts"])
        y = ARENA_FLOOR + 1
        cargo = r"(\d+) minecraft:(\w+_concrete)"
        initial = re.findall(f"setblock 4 {y} " + cargo, functions["build"])
        self.assertEqual([int(z) for z, _ in initial], list(range(16)))
        self.assertEqual(len({block for _, block in initial}), 16)
        self.assertEqual(
            re.findall(f"if block 5 {y} " + cargo, functions["pull"]), initial
        )
        self.assertEqual(
            re.findall(f"if block 4 {y} " + cargo, functions["home"]), initial
        )
        self.assertEqual(functions["pull"].count("minecraft:piston_head["), 16)
        self.assertLess(
            functions["pull"].rindex("if block"), functions["pull"].index("fill ")
        )
        self.assertEqual(functions["home"].count("minecraft:air"), 16)

    def test_farm_checks_each_sticky_block_and_the_colored_tip(self) -> None:
        pack = self.root / "takt_stress"
        tick_scenario("piston-farm").write_pack(pack)
        functions = pack / "data/takt_stress/function"
        build = (functions / "build.mcfunction").read_text(encoding="utf-8")
        pull = (functions / "pull.mcfunction").read_text(encoding="utf-8")
        home = (functions / "home.mcfunction").read_text(encoding="utf-8")
        y = ARENA_FLOOR + 1
        for z, color in enumerate(pistons.COLORS):
            sticky = "honey_block" if z % 2 else "slime_block"
            for x in range(4, 15):
                block = f"{color}_concrete" if x == 14 else sticky
                cell = f"{y} {z} minecraft:{block}"
                self.assertIn(f"setblock {x} {cell}", build)
                self.assertIn(f"if block {x + 1} {cell}", pull)
                self.assertIn(f"if block {x} {cell}", home)
            self.assertIn(f"if block 15 {y} {z} minecraft:air", home)

    def test_single_pistons_have_independent_power_and_one_block_each(self) -> None:
        pack = self.root / "takt_stress"
        tick_scenario("piston-single").write_pack(pack)
        functions = pack / "data/takt_stress/function"
        build = (functions / "build.mcfunction").read_text(encoding="utf-8")
        push = (functions / "push.mcfunction").read_text(encoding="utf-8")
        pull = (functions / "pull.mcfunction").read_text(encoding="utf-8")
        home = (functions / "home.mcfunction").read_text(encoding="utf-8")
        bases = re.findall(r"setblock 3 (\d+) (\d+) minecraft:sticky_piston", build)
        self.assertEqual(len(bases), 16)
        positions = [(int(y), int(z)) for y, z in bases]
        for i, (y, z) in enumerate(positions):
            for other_y, other_z in positions[:i]:
                self.assertGreaterEqual(abs(y - other_y) + abs(z - other_z), 4)
            cargo = f"{y} {z} minecraft:{pistons.COLORS[i]}_concrete"
            self.assertIn(f"setblock 4 {cargo}", build)
            self.assertIn(f"setblock 2 {y} {z} minecraft:redstone_block", push)
            self.assertIn(f"setblock 2 {y} {z} minecraft:air", pull)
            self.assertIn(f"if block 5 {cargo}", pull)
            self.assertIn(f"if block 4 {cargo}", home)

    def test_timing_probes_and_explosion_checks(self) -> None:
        for name in ("pistons", "piston-farm", "piston-single"):
            scenario = tick_scenario(name)
            self.assertEqual(
                scenario.probes, () if name == "pistons" else ("piston-movement",)
            )
            with self.assertRaisesRegex(ValueError, "explosions"):
                scenario.validate(Snapshot(2400, sample(1920), explosions=1))

    def test_report_counts_only_measured_strokes(self) -> None:
        path = self.root / "work.json"
        counts = {
            "initial": sample(0),
            "before": sample(5760),
            "after": sample(7680),
            "delta": {**sample(1920), "piston_home": 0},
        }
        path.write_text(json.dumps(counts), encoding="utf-8")
        work = read_actions(path, tick_scenario("pistons").metrics, stress=True)
        self.assertEqual(
            work,
            {
                "start_piston_home": 16,
                "end_piston_home": 16,
                "piston_pushes": 1920,
                "piston_returns": 1920,
            },
        )

    def test_missed_stroke_or_misplaced_block_fails_at_every_boundary(self) -> None:
        for boundary in range(3):
            for key in sample(0):
                counts = [sample(0), sample(5760), sample(7680)]
                counts[boundary][key] += 1 if boundary == 0 else -1
                with (
                    self.subTest(boundary=boundary, key=key),
                    self.assertRaises(ValueError),
                ):
                    tick_scenario("pistons").validate(
                        Snapshot((0, 7200, 9600)[boundary], counts[boundary])
                    )

    def test_requires_complete_cycles_and_sprint(self) -> None:
        for args in ((7200, 2400, False), (7199, 2400, True), (7200, 2401, True)):
            with self.assertRaises(ValueError):
                warmup, ticks, sprint = args
                case = tick_scenario("pistons")
                case.validate_mode(sprint)
                case.validate(Snapshot(warmup, sample(5760)))
                case.validate(Snapshot(warmup + ticks, sample(7680)))
