"""Exercise the local benchmark protocol without starting Minecraft"""

from contextlib import redirect_stderr, redirect_stdout
from io import StringIO
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch
from zipfile import ZipFile

import benchmark_report
import server_benchmark as runner
from tools.server.config import LOCAL


def write_probe(directory: Path, ticks: int) -> None:
    runner.write_json(
        directory / "taktbench-metrics.json",
        dict(
            ticks=ticks,
            startEpochMillis=1000,
            endEpochMillis=1000 + ticks,
            wallNanos=ticks * 1_000_000,
            serverAllocatedBytes=1,
            processAllocatedBytes=2,
            serverCpuNanos=3,
            processCpuNanos=4,
            gcCollections=0,
            gcMillis=0,
        ),
    )
    with (directory / "taktbench-ticks.csv").open("w", encoding="utf-8") as output:
        output.write("tick,nanos,startEpochNanos\n")
        for i in range(ticks):
            output.write(f"{i},1000000,{(1000 + i) * 1_000_000}\n")


def waves(n: int) -> dict[str, int]:
    return {"waves": n, "pushed": 12 * n}


def flow(elapsed: int, passes: int, moving: int) -> dict[str, int]:
    return dict(
        dropped_items=2304,
        item_units=2304,
        moving_items=moving,
        flow_recycled=passes,
        flow_elapsed=elapsed,
    )


class BenchmarkTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))
        fixture = self.root / "fixture"
        (fixture / "mods").mkdir(parents=True)
        (fixture / runner.WORLD).mkdir()
        runner.write_json(
            fixture / "takt-bench-fixture.json",
            {"worldSha256": runner.world_digest(fixture / runner.WORLD), "mods": {}},
        )
        self.results = self.root / "results"
        self.last = self.results / "02-02-A"
        self.args = runner.Arguments(
            fixture=fixture,
            java=Path("java"),
            output=self.results,
            variant=[],
            variant_config=[],
            probe=self.jar("benchmark", "takt_benchmark_probe"),
            without_takt=False,
            workload="stress",
            scenario="tnt",
            warmup=7200,
            ticks=2400,
            repeats=2,
            cpus=(0, 1, 2),
            jfr=False,
            spark=False,
            sprint=True,
            movement_queue=False,
        )
        self.variants("A", "B")
        self.initial = waves(0)
        self.before = waves(360)
        self.after = waves(480)
        self.blasts = [4680, 1560, 0, 10000, 0, 10000]
        self.started: list[str] = []
        self.interrupt = False
        self.workspaces: list[Path] = []
        self.enterContext(patch.object(runner, "start_benchmark", self.start))
        self.enterContext(
            patch.object(runner.Server, "stop", autospec=True, side_effect=self.stop)
        )
        self.enterContext(patch.object(runner.tnt, "arm_burst"))
        self.enterContext(redirect_stdout(StringIO()))

    def jar(self, name: str, mod: str) -> Path:
        path = self.root / f"{name}.jar"
        with ZipFile(path, "w") as archive:
            archive.writestr("fabric.mod.json", '{"id":"' + mod + '"}')
            archive.writestr("build", name)
        return path

    def variants(self, *labels: str) -> None:
        self.args.variant = []
        self.args.variant_config = []
        for i, label in enumerate(labels):
            jar = self.jar(f"build{i}", "takt")
            config = self.root / f"config{i}.properties"
            config.write_text(f"mixin.spawning={str(i == 0).lower()}", encoding="utf-8")
            self.args.variant.append((label, jar))
            self.args.variant_config.append((label, config))

    def start(self, args: runner.Arguments, instance: runner.Server) -> Mock:
        directory = instance.directory
        target = instance.results
        assert target is not None
        self.workspaces.append(directory)
        self.started.append(target.name)
        label = target.name.split("-")[-1]
        for file, inputs in [
            ("mods/takt.jar", args.variant),
            ("config/takt.properties", args.variant_config),
        ]:
            self.assertEqual(
                (directory / file).read_bytes(), dict(inputs)[label].read_bytes()
            )
        blasts = iter(self.blasts)

        def probe(console: Mock, ticks: int, sprint: bool) -> int:
            write_probe(directory, ticks)
            return next(blasts)

        self.enterContext(
            patch.object(runner, "spawn_stress", return_value=self.initial)
        )
        self.enterContext(
            patch.object(runner, "stress_counts", side_effect=[self.before, self.after])
        )
        self.enterContext(patch.object(runner, "probe_ticks", probe))
        return Mock()

    def stop(self, instance: runner.Server) -> None:
        if self.interrupt and instance.results == self.last:
            raise RuntimeError("interrupted during shutdown")

    def report(self, expected: int) -> str:
        output = StringIO()
        with redirect_stdout(output), redirect_stderr(output):
            status = benchmark_report.report(self.results, None)
        self.assertEqual(status, expected, output.getvalue())
        return output.getvalue()

    def check_incomplete(self) -> None:
        output = self.report(1)
        self.assertIn("A: 1 run(s)", output)
        self.assertIn("B: 2 run(s)", output)
        self.assertIn(self.last.name, output)

    def test_incomplete_fourth_wave_run_is_excluded(self) -> None:
        runner.run(self.args)
        path = self.last / "taktbench-workload.json"
        counts = benchmark_report.read_json(path)
        counts.update(after=waves(479), delta=waves(119))
        runner.write_json(path, counts)
        self.check_incomplete()

    def test_complete_comparison(self) -> None:
        runner.run(self.args)
        self.assertEqual(self.started, ["01-01-A", "01-02-B", "02-01-B", "02-02-A"])
        self.assertEqual(self.report(0).count("2 run(s)"), 2)
        self.assertFalse(any(d.exists() for d in self.workspaces))
        for name in self.started:
            run = self.results / name
            for folder in ("mods", "config", runner.WORLD):
                self.assertFalse((run / folder).exists())

    def test_keep_only_measurements_and_profiles(self) -> None:
        source = self.root / "run"
        (source / "config/spark").mkdir(parents=True)
        self.results.mkdir()
        for path in (
            "taktbench.jfr",
            "config/spark/run.sparkprofile",
            "server.jar",
            "server.properties",
        ):
            (source / path).write_bytes(b"sample")
        runner.collect_results(source, self.results)
        self.assertEqual(
            {p.name for p in self.results.iterdir()},
            {"taktbench.jfr", "run.sparkprofile"},
        )

    def test_interrupted_shutdown(self) -> None:
        self.interrupt = True
        with self.assertRaisesRegex(RuntimeError, "interrupted"):
            runner.run(self.args)
        self.assertFalse(any(d.exists() for d in self.workspaces))
        self.check_incomplete()

    def test_unfinished_burst(self) -> None:
        self.blasts[-1] = 9999
        with self.assertRaisesRegex(ValueError, "burst"):
            runner.run(self.args)
        self.assertIn("A: no complete runs", self.report(1))

    def test_incomplete_waves_stop_before_bursts(self) -> None:
        self.blasts[1] -= 1
        with patch.object(runner, "measure_bursts") as bursts:
            with self.assertRaisesRegex(ValueError, "120 waves"):
                runner.run(self.args)
            bursts.assert_not_called()
        self.assertIn("A: no complete runs", self.report(1))

    def test_report_rechecks_each_explosion_count(self) -> None:
        runner.run(self.args)
        path = self.last / "taktbench-workload.json"
        counts = benchmark_report.read_json(path)
        totals = benchmark_report.action_counts(counts["explosions"], "explosions")
        for label in ("warmup", "measurement", "first", "repeat"):
            with self.subTest(label=label):
                counts["explosions"] = {**totals, label: totals[label] - 1}
                runner.write_json(path, counts)
                self.check_incomplete()

    def test_missing_probe_outputs(self) -> None:
        runner.run(self.args)
        for name in ("first-metrics.json", "repeat-ticks.csv", "taktbench-ticks.csv"):
            with self.subTest(name=name):
                path = self.last / name
                data = path.read_bytes()
                path.unlink()
                try:
                    self.check_incomplete()
                finally:
                    path.write_bytes(data)

    def test_partial_burst_metrics_are_not_a_complete_run(self) -> None:
        runner.run(self.args)
        runner.write_json(self.last / "repeat-metrics.json", {"ticks": 1})
        self.check_incomplete()

    def use_flow(self) -> None:
        self.args.scenario = "moving-drops"
        self.initial = flow(0, 0, 0)
        self.before = flow(7201, 200, 2304)
        self.after = flow(9602, 400, 2303)
        self.blasts = [0, 0]

    def test_movement_is_a_snapshot(self) -> None:
        self.use_flow()
        runner.run(self.args)
        self.assertIn("end_moving_items=2303", self.report(0))

    def test_return_on_sprint_transition(self) -> None:
        self.use_flow()
        self.args.warmup = 7199
        self.before["flow_elapsed"] = 7200
        self.after["flow_elapsed"] = 9601
        with self.assertRaisesRegex(ValueError, "transition"):
            runner.run(self.args)
        self.assertIn("A: no complete runs", self.report(1))

    def test_reject_invalid_flow(self) -> None:
        self.use_flow()
        self.after["moving_items"] = 2304
        runner.run(self.args)
        path = self.last / "taktbench-workload.json"
        counts = benchmark_report.read_json(path)
        counts["delta"] = {
            **benchmark_report.action_counts(counts["delta"], "delta"),
            "flow_recycled": 199,
        }
        runner.write_json(path, counts)
        self.check_incomplete()
        for key, value in (
            ("flow_elapsed", 9603),
            ("item_units", 2303),
            ("flow_recycled", 200),
            ("moving_items", 0),
        ):
            with self.subTest(key=key):
                after = {**self.after, key: value}
                counts["after"] = after
                counts["delta"] = {k: v - self.before[k] for k, v in after.items()}
                runner.write_json(path, counts)
                self.check_incomplete()

    def test_mixed_actions_and_smoke_mode(self) -> None:
        self.args.scenario = None
        self.args.workload = "mixed"
        self.blasts = [0, 0]
        start = {f"{name}_{label}": 0 for (name, _), label in runner.STATS.items()}
        end = dict.fromkeys(start, 1)
        with (
            patch.object(runner, "spawn_workload"),
            patch.object(runner, "work_counts", side_effect=[start, end] * 5),
            patch.object(runner, "sleep"),
        ):
            runner.run(self.args)
            self.report(0)
            self.variants("A")
            self.args.output = self.root / "smoke"
            self.args.sprint = False
            self.args.probe = None
            self.args.repeats = 1
            runner.run(self.args)
            self.assertFalse(
                (self.args.output / "01-01-A" / benchmark_report.COMPLETE).exists()
            )

    def test_worldgen_requires_results(self) -> None:
        self.args.workload = "worldgen"
        self.args.dimension = "minecraft:overworld"
        self.args.scenario = self.args.probe = None
        self.args.sprint = False

        def worldgen(args: runner.Arguments, directory: Path, console: Mock) -> None:
            runner.write_json(
                directory / "taktbench-worldgen.json",
                dict(
                    processedChunks=1,
                    wallNanos=1000000,
                    radius=8,
                    center=[0, 0],
                    dimension=args.dimension,
                ),
            )

        with patch.object(runner, "measure_worldgen", worldgen):
            runner.run(self.args)
        self.report(0)
        (self.last / "taktbench-worldgen.json").unlink()
        self.check_incomplete()

    def test_labels_cannot_overwrite_inputs(self) -> None:
        for labels in (("A", "a"), ("A", "probe")):
            with self.subTest(labels=labels):
                self.args.output = self.root / labels[1]
                self.variants(*labels)
                with self.assertRaises(ValueError):
                    runner.run(self.args)
                self.assertFalse(self.started)

    def test_corrupted_snapshot_never_reaches_a_server(self) -> None:
        copy = shutil.copy2
        for broken in (self.args.variant[1][1], self.args.variant_config[1][1]):
            with self.subTest(broken=broken):

                def corrupt(source: Path, target: Path) -> Path:
                    copied = Path(copy(source, target))
                    if source == broken:
                        copied.write_bytes(b"corrupt")
                    return copied

                self.args.output = self.root / broken.stem
                with (
                    patch.object(shutil, "copy2", corrupt),
                    self.assertRaises(ValueError),
                ):
                    runner.run(self.args)
                self.assertFalse(self.started)
