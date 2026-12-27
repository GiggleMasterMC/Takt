"""Exercise comparison acceptance without starting a server"""

from contextlib import redirect_stderr, redirect_stdout
from io import BytesIO, StringIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from tools.analysis.jfr import summarize_events
from tools.analysis.report import (
    COMPLETE,
    WORLDGEN_COLUMNS,
    WORLDGEN_METRICS,
    completion,
    Measurement,
    RunPath,
    TickSample,
    planned_runs,
    report,
    work_issues,
)
from tools.benchmark.metrics import describe
from tools.benchmark.schedule import Comparison, MEASUREMENT_TICKS, WARMUP_TICKS
from tools.server.config import LOCAL
from tools.variant import Variant


def manifest() -> dict[str, object]:
    return {
        "workload": "mixed",
        "variants": {"stock": None, "patch": "a" * 64},
        "variantConfigs": {},
        "orders": [["stock", "patch"], ["patch", "stock"]],
        "warmupTicks": 7200,
        "measureTicks": 2400,
        "probe": "b" * 64,
    }


class ScheduleTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.results = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))

    def test_preview_and_report_follow_the_same_order(self) -> None:
        baseline = Variant.without_takt("stock")
        candidate = Variant.from_jar(Path("test.jar"), "patch")
        preview = Comparison(baseline, candidate).schedule()
        self.assertEqual(preview, (baseline, candidate, candidate, baseline))
        self.assertEqual((WARMUP_TICKS, MEASUREMENT_TICKS), (7200, 2400))
        runs, issues = planned_runs(self.results, manifest())
        self.assertFalse(issues)
        self.assertEqual([run.variant for run in runs], [v.name for v in preview])
        with self.assertRaisesRegex(ValueError, "unique"):
            Comparison(baseline, Variant.from_jar(Path("test.jar"), "STOCK"))

    def test_invalid_comparisons(self) -> None:
        for key, value in (
            ("orders", [["stock", "patch"]]),
            ("orders", [["stock", "patch"], ["stock", "patch"]]),
            ("orders", [["patch", "stock"], ["stock", "patch"]]),
            ("warmupTicks", 7199),
            ("measureTicks", 2399),
            ("probe", None),
            ("variantConfigs", {"stock": "a" * 64}),
            ("variants", {"stock": "a" * 64, "patch": "a" * 64}),
            ("variants", {"stock": None, "patch": "missing"}),
        ):
            with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                planned_runs(self.results, {**manifest(), key: value})

    def test_worldgen_requires_equivalent_work_before_medians(self) -> None:
        plan = manifest()
        plan.update(
            workload="worldgen",
            region={"dimension": "minecraft:the_nether", "radius": 8, "center": [0, 0]},
            probe=None,
            metrics=describe(WORLDGEN_METRICS),
            performanceColumns=list(WORLDGEN_COLUMNS),
        )
        (self.results / "benchmark.json").write_text(json.dumps(plan), encoding="utf-8")
        runs, _ = planned_runs(self.results, plan)
        metrics = {
            "dimension": "minecraft:the_nether",
            "radius": 8,
            "center": [0, 0],
            "wallNanos": 500,
            "processedChunks": 100,
        }
        filename = "taktbench-worldgen.json"
        for run in runs:
            run.path.mkdir()
            (run.path / COMPLETE).write_text(
                completion(run.path, plan), encoding="utf-8"
            )
            (run.path / filename).write_text(json.dumps(metrics), encoding="utf-8")
        self.assertIn("Per-variant medians", self.summary(0))
        for key, value in (
            ("center", [0, 1]),
            ("radius", 9),
            ("dimension", "minecraft:overworld"),
            ("processedChunks", 101),
        ):
            with self.subTest(key=key):
                (runs[1].path / filename).write_text(
                    json.dumps({**metrics, key: value}), encoding="utf-8"
                )
                self.assertNotIn("Per-variant medians", self.summary(1))
        (runs[1].path / filename).write_text(json.dumps(metrics), encoding="utf-8")
        (runs[3].path / COMPLETE).unlink()
        incomplete = self.summary(1)
        self.assertIn("02-02-stock", incomplete)
        self.assertNotIn("Per-variant medians", incomplete)

    def summary(self, expected: int) -> str:
        output = StringIO()
        with redirect_stdout(output), redirect_stderr(output):
            self.assertEqual(report(self.results, None), expected, output.getvalue())
        return output.getvalue()

    def test_flow_snapshots_may_vary_but_recycled_totals_must_match(self) -> None:
        def flow(name: str, moving: int, recycled: int) -> Measurement:
            counts = {"flow_recycled": recycled}
            return Measurement(
                RunPath(self.results / name, name),
                (),
                counts,
                "",
                diagnostics={"end_moving_items": moving},
            )

        baseline = flow("stock", 2304, 200)
        same = flow("patch", 2303, 200)
        less = flow("patch", 2303, 199)
        self.assertEqual(work_issues([baseline, same]), [])
        self.assertIn("flow_recycled", work_issues([baseline, less])[0])

    def test_jfr_attributes_only_server_samples_inside_the_worst_tick(self) -> None:
        def sample(thread: str, time: str, method: str) -> str:
            return f"""
                <event type="jdk.ExecutionSample">
                  <value name="startTime">1970-01-01T00:00:{time}Z</value>
                  <struct name="sampledThread"><value name="javaName">{thread}</value></struct>
                  <struct name="stackTrace"><array name="frames"><struct><struct name="method">
                    <struct name="type"><value name="name">example/Game</value></struct>
                    <value name="name">{method}</value>
                  </struct></struct></array></struct>
                </event>"""

        events = (
            sample("Server thread", "00.990", "outside"),
            sample("Server thread", "01.001", "tick"),
            sample("worker", "01.001", "workerTask"),
            sample("Server thread", "01.015", "later"),
            """<event type="jdk.GCPhasePause">
                <value name="startTime">1970-01-01T00:00:01.005Z</value>
                <value name="duration">PT0.003S</value>
            </event>""",
        )
        xml = f"<recording><events>{''.join(events)}</events></recording>"
        tick = TickSample(10_000_000, 1_000_000_000, 42)
        summary = summarize_events(BytesIO(xml.encode()), (1000, 1100), (tick,))
        self.assertIn("GC overlap at or above p99: 1/1", summary)
        self.assertIn("Execution samples: 3", summary)
        self.assertIn(
            "Server stack at tick 42: 1/1 samples: example.Game.tick", summary
        )
        self.assertNotIn("outside", summary)
