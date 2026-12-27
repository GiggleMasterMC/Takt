"""Reopen a four-run benchmark after its scenario has been removed"""

from dataclasses import replace
from pathlib import Path
import subprocess
import sys
import unittest
from unittest.mock import Mock, patch

from tools import scenarios
from tools.analysis.report import as_object, read_json
from tools.benchmark import runner
from tools.benchmark.scenarios import stress
from tools.checks import test_benchmark


SCENARIO = """
from tools.benchmark.metrics import Metric, Role, Source
from tools.benchmark.scenario import Scenario

class ItemLane(Scenario):
    metrics = (
        Metric("moved", "items", Role.WORK, Source.DELTA),
        Metric("noise", "events", Role.DIAGNOSTIC, Source.SNAPSHOT),
    )

    def build(self, pack):
        pack.function("build", ["say TAKT_STRESS_BUILT"])

    def validate(self, sample):
        assert 0 <= sample.counts["moved"] <= sample.ticks
"""


class SavedReportTests(unittest.TestCase):
    def run_lane(self, last_moved: int = 9600) -> test_benchmark.BenchmarkTests:
        case = test_benchmark.BenchmarkTests()
        self.addCleanup(case.doCleanups)
        case.setUp()
        case.args = replace(case.args, scenario="item-lane")
        case.blasts = [0, 0]
        case.initial = {"moved": 0, "noise": 0}
        case.before = {"moved": 7200, "noise": 100}

        def start(args: runner.Benchmark, instance: runner.Server) -> Mock:
            moved = last_moved if instance.results == case.last else 9600
            case.after = {"moved": moved, "noise": 70 + len(case.started)}
            return case.start(args, instance)

        module = case.root / "item_lane.py"
        module.write_text(SCENARIO, encoding="utf-8")
        stress.catalog.cache_clear()
        try:
            with (
                patch.object(scenarios, "__path__", [str(case.root)]),
                patch.object(runner, "start_benchmark", start),
            ):
                runner.run(case.args)
        finally:
            stress.catalog.cache_clear()
            sys.modules.pop("tools.scenarios.item_lane", None)
            module.unlink()
        return case

    def test_cli_accepts_different_diagnostics_without_scenario(self) -> None:
        case = self.run_lane()
        result = subprocess.run(
            [sys.executable, "-B", "-m", "tools", "report", str(case.results)],
            cwd=Path(__file__).resolve().parents[2],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("item-lane", result.stdout)
        self.assertEqual(result.stdout.count("moved=2400 items"), 4)
        for noise in range(70, 74):
            self.assertIn(f"end_noise={noise} events", result.stdout)
        self.assertIn("Per-variant medians", result.stdout)
        self.assertEqual(result.stdout.count("2 run(s)"), 2)

    def test_report_does_not_import_a_changed_definition(self) -> None:
        case = self.run_lane()
        (case.root / "item_lane.py").write_text(
            'raise RuntimeError("scenario imported during report")', encoding="utf-8"
        )
        with patch.object(scenarios, "__path__", [str(case.root)]):
            self.assertIn("moved=2400 items", case.report(0))

    def test_missing_work_in_every_run(self) -> None:
        case = self.run_lane()
        for name in case.started:
            path = case.results / name / "taktbench-workload.json"
            sample = read_json(path)
            for key in ("initial", "before", "after", "delta"):
                del as_object(sample[key], key)["moved"]
            runner.write_json(path, sample)
        output = case.report(1)
        self.assertIn("moved", output)
        self.assertNotIn("Per-variant medians", output)

    def test_invalid_work_samples(self) -> None:
        case = self.run_lane()
        path = case.last / "taktbench-workload.json"
        for reason, after, delta in (
            ("moved must be an integer", "9600", 2400),
            ("Invalid work deltas", 9600, 2399),
            ("Counter moved went backwards", 7199, -1),
            ("Validated inputs changed", 9599, 2399),
        ):
            with self.subTest(reason=reason):
                sample = read_json(path)
                as_object(sample["after"], "after")["moved"] = after
                as_object(sample["delta"], "delta")["moved"] = delta
                runner.write_json(path, sample)
                output = case.report(1)
                self.assertIn(f"{path.parent.name}: {reason}", output)
                self.assertIn("A: 1 run(s)", output)
                self.assertNotIn("Per-variant medians", output)

    def test_internally_consistent_but_unequal_work(self) -> None:
        case = self.run_lane(last_moved=9599)
        output = case.report(1)
        self.assertIn("Different work for moved", output)
        self.assertNotIn("Per-variant medians", output)
