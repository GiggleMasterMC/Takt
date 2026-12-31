"""Exercise comparison acceptance without starting a server"""

from contextlib import redirect_stderr, redirect_stdout
from io import BytesIO, StringIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from tools.analysis.jfr import summarize_events
from tools.analysis.repeats import repeat_summary, wave_samples, window_summary
from tools.analysis.report import (
    COMPLETE,
    WORLDGEN_COLUMNS,
    WORLDGEN_METRICS,
    completion,
    host_summary,
    Measurement,
    RunPath,
    TickSample,
    planned_runs,
    report,
    work_issues,
)
from tools.benchmark.metrics import describe
from tools.benchmark.schedule import Comparison, MEASUREMENT_TICKS, Order, WARMUP_TICKS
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
        self.assertEqual((WARMUP_TICKS, MEASUREMENT_TICKS), (7200, 2400))
        for order, expected in (
            (Order.ABBA, [["stock", "patch"], ["patch", "stock"]]),
            (Order.BAAB, [["patch", "stock"], ["stock", "patch"]]),
            (Order.AAAA, [["stock", "stock"], ["stock", "stock"]]),
            (Order.BBBB, [["patch", "patch"], ["patch", "patch"]]),
        ):
            preview = Comparison(baseline, candidate, order).schedule()
            runs, issues = planned_runs(
                self.results, {**manifest(), "orders": expected}
            )
            self.assertFalse(issues)
            self.assertEqual([run.variant for run in runs], [v.name for v in preview])
        with self.assertRaisesRegex(ValueError, "unique"):
            Comparison(baseline, Variant.from_jar(Path("test.jar"), "STOCK"))

    def test_saved_continuous_sprints_use_the_recorded_warmup(self) -> None:
        data = manifest()
        data.update(
            workload="stress",
            probes=["tnt-waves"],
            sprint=True,
            continuous=True,
            measureTicks=12_000,
        )
        for warmup in (36_000, 40_800):
            runs, issues = planned_runs(self.results, {**data, "warmupTicks": warmup})
            self.assertEqual(len(runs), 4)
            self.assertFalse(issues)
        for warmup in (0, 40_799, 90_000):
            with self.assertRaisesRegex(ValueError, "continuous sprint windows"):
                planned_runs(self.results, {**data, "warmupTicks": warmup})

    def test_invalid_comparisons(self) -> None:
        for key, value in (
            ("orders", [["stock", "patch"]]),
            ("orders", [["stock", "patch"], ["stock", "patch"]]),
            ("orders", [["patch", "stock"], ["patch", "stock"]]),
            ("orders", [["patch", "patch"], ["stock", "stock"]]),
            ("warmupTicks", 7199),
            ("measureTicks", 2399),
            ("probe", None),
            ("variantConfigs", {"stock": "a" * 64}),
            ("variants", {"stock": "a" * 64, "patch": "a" * 64}),
            ("variants", {"stock": None, "patch": "missing"}),
        ):
            with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                planned_runs(self.results, {**manifest(), key: value})

    def test_wave_control_ticks_must_align_with_the_tick_probe(self) -> None:
        path = self.results / "taktbench-waves.csv"
        nanos = [2_000_000, 500_000, 5_000_000]
        header = "index,spawned,blasts\n"
        path.write_text(header + "0,13,0\n1,0,0\n2,0,13\n")
        self.assertEqual(
            wave_samples(path, nanos, 1),
            {"blast": [5000000], "setup": [2000000], "other": [500000]},
        )
        for last in ("", "1,0,13", "2,13,13", "2,0,0", "2,0,-1", "2,0,13\n3,0,0"):
            with self.subTest(last=last), self.assertRaises(ValueError):
                path.write_text(header + "0,13,0\n1,0,0\n" + last)
                wave_samples(path, nanos, 1)

    def test_warmup_tail_excludes_the_cold_start(self) -> None:
        warm = [99_000_000, 99_000_000, 5_000_000, 3_000_000]
        measured = [3_000_000, 1_000_000, 1_000_000, 1_000_000]
        summary = window_summary("blast", warm, measured)
        self.assertIn("4.000 / 2.000 / 1.000 ms (-50.0%)", summary)

    def test_control_data_is_explicit_and_never_accepted_as_abba(self) -> None:
        plan = manifest()
        plan.update(
            variants={"stock": None, "patch": None}, orders=[["patch", "patch"]] * 2
        )
        runs, issues = planned_runs(self.results, plan)
        self.assertFalse(issues)
        self.assertEqual([run.variant for run in runs], ["patch"] * 4)
        plan["orders"] = manifest()["orders"]
        with self.assertRaisesRegex(ValueError, "identical"):
            planned_runs(self.results, plan)

    def test_host_summary_distinguishes_unavailable_sensors_from_zero(self) -> None:
        path = self.results / "taktbench-host.json"
        host = dict(
            cpuPercent=[25, 75],
            performancePercent={},
            cpuTemperatureC=None,
            availableBytes=2**30,
        )
        path.write_text(json.dumps(host))
        self.assertIn(
            "host CPU 50.0%, relative to nominal [n/a], CPU temperature n/a",
            host_summary(path),
        )
        path.write_text(
            json.dumps(
                {**host, "performancePercent": {"8": 114.2}, "cpuTemperatureC": 53}
            )
        )
        self.assertIn("[8=114.2%], CPU temperature 53.0 C", host_summary(path))
        path.write_text(json.dumps({**host, "cpuPercent": []}))
        with self.assertRaisesRegex(ValueError, "CPU counters"):
            host_summary(path)

    def test_repeat_warning_names_the_slower_run_in_either_direction(self) -> None:
        first = {"blast": 1.0, "setup": 1.2, "other": 0.0, "max": 2.0}
        second = {"blast": 1.2, "setup": 1.0, "other": 0.0, "max": 3.9}
        report = repeat_summary("A1", "A2", first, second)
        self.assertIn("WARNING: A1 higher on setup", report)
        self.assertIn("WARNING: A2 higher on blast", report)
        self.assertEqual(report.count("WARNING"), 2)
        self.assertNotIn("WARNING", repeat_summary("A1", "A2", first, first))
        second["max"] = 4.0
        self.assertIn("higher on blast, max", repeat_summary("A1", "A2", first, second))

    def test_worldgen_requires_equivalent_work_before_medians(self) -> None:
        plan = manifest()
        plan.update(
            workload="worldgen",
            region={"dimension": "minecraft:the_nether", "radius": 8, "center": [0, 0]},
            probe=None,
            metrics=describe(WORLDGEN_METRICS[:1]),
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
