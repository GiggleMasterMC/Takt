"""Exercise the local benchmark protocol without starting Minecraft"""

from contextlib import nullcontext, redirect_stderr, redirect_stdout
from io import StringIO
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch
from zipfile import ZipFile

from dataclasses import replace
from tools.analysis.parity import EXPECTED
from tools.checks.test_parity import hit, push
from tools.analysis import report as benchmark_report
from tools.benchmark import runner
from tools.benchmark.schedule import Order, WARMUP_TICKS
from tools.scenarios.moving_drops import validate_flow_clock
from tools.scenarios.mixed import Mixed
from tools.environment import Environment, ModSelection
from tools.takt import FeatureStatus, RuntimeState
from tools.variant import Variant, ResolvedVariant
from tools.scenarios import tnt
from tools.server.config import LOCAL


def write_probe(directory: Path, ticks: int, warmup: int = WARMUP_TICKS) -> None:
    start = 0 if ticks == warmup else warmup
    runner.write_json(
        directory / "taktbench-metrics.json",
        dict(
            ticks=ticks,
            startEpochMillis=1000 + start,
            endEpochMillis=1000 + start + ticks,
            jitIntervalTicks=600,
            jitMillis=[25] * ((ticks + 599) // 600),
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
        for i in range(start, start + ticks):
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
        (fixture / "libraries").mkdir()
        (fixture / "versions").mkdir()
        (fixture / "eula.txt").touch()
        (fixture / runner.WORLD).mkdir()
        runner.write_json(
            fixture / "takt-bench-fixture.json",
            {"worldSha256": runner.world_digest(fixture / runner.WORLD), "mods": {}},
        )
        self.results = self.root / "results"
        self.last = self.results / "02-02-A"
        self.args = runner.Benchmark(
            fixture=fixture,
            java=Path("java"),
            output=self.results,
            comparison=self.variants("A", "B"),
            environment=Environment("test", ModSelection.pack()),
            probe=self.jar("benchmark", "takt_benchmark_probe"),
            scenario="tnt",
            cpus=(0, 1, 2),
            jfr=False,
            spark=False,
            sprint=True,
            movement_queue=False,
        )
        self.enterContext(patch.object(runner.RuntimeState, "capture", self.state))
        self.enterContext(
            patch.object(runner, "background_load", return_value=nullcontext())
        )
        self.enterContext(patch.object(runner, "observe", return_value=nullcontext()))
        self.change_inputs = False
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
        self.enterContext(patch.object(tnt, "arm_burst"))
        self.enterContext(patch.object(runner.replay, "start"))
        self.enterContext(patch.object(runner.replay, "capture", self.capture))
        self.enterContext(redirect_stdout(StringIO()))

    def capture(self, server: runner.Server, name: str, target: Path) -> None:
        self.assertEqual(name, "tnt")
        runner.write_json(
            target / "taktbench-replay.json",
            {
                key: 1 if value is None else value
                for key, value in EXPECTED[name].items()
            },
        )
        (target / "taktbench-hits.bin").write_bytes(b"".join(hit(i) for i in range(4)))
        (target / "taktbench-pushes.bin").write_bytes(push(1) * 6)

    def test_burst_limit_is_reported_separately_from_waves(self) -> None:
        runner.run(self.args)
        log = self.last / "bench-console.log"
        limit = "Command execution stopped due to limit (executed 65536 commands)\n"
        log.write_text(
            "TAKT_BENCH_DONE ticks=2400 explosions=1560\nTAKT_BURST_READY\n"
            + limit
            + "TAKT_BURST_READY\n"
            + limit,
            encoding="utf-8",
        )
        self.assertIn("first, repeat", self.report(0))
        log.write_text(limit, encoding="utf-8")
        output = self.report(1)
        self.assertIn("before waves finished", output)
        self.assertNotIn("Per-variant medians", output)

    def test_bad_trace_prevents_warmup(self) -> None:
        def reordered(server: runner.Server, name: str, target: Path) -> None:
            self.capture(server, name, target)
            if target.name == "B":
                (target / "taktbench-hits.bin").write_bytes(
                    b"".join(hit(i) for i in (0, 2, 1, 3))
                )

        with (
            patch.object(runner.replay, "capture", reordered),
            self.assertRaisesRegex(ValueError, "hit 2 differs in target"),
        ):
            runner.run(self.args)
        self.assertEqual(self.started, [])
        self.assertIn("TNT parity failed", self.report(1))

    def test_report_rechecks_traces_before_aggregating(self) -> None:
        runner.run(self.args)
        path = self.results / "parity/B/taktbench-replay.json"
        counts = benchmark_report.read_json(path)
        for key in ("world", "rng", "hits", "blocks", "items", "drops", "damage"):
            with self.subTest(key=key):
                runner.write_json(path, {**counts, key: 42})
                output = self.report(1)
                self.assertIn(key, output)
                self.assertNotIn("2 run(s)", output)
        runner.write_json(path, counts)
        (path.parent / "taktbench-pushes.bin").unlink()
        self.assertIn("taktbench-pushes.bin", self.report(1))

    def jar(self, name: str, mod: str) -> Path:
        path = self.root / f"{name}.jar"
        with ZipFile(path, "w") as archive:
            archive.writestr("fabric.mod.json", '{"id":"' + mod + '"}')
            archive.writestr("build", name)
            if mod == "takt_benchmark_probe":
                archive.writestr(
                    "taktbench-probes.json",
                    '{"samples":["explosion-seed","movement-queue","piston-movement","tnt-waves"],"replays":["tnt"]}',
                )
            if mod == "takt":
                archive.writestr(
                    "takt-features.json",
                    '[{"id":"mixin.spawning","enabledByDefault":true}]',
                )
        return path

    def variants(self, a: str, b: str) -> runner.Comparison:
        def make(label: str, i: int) -> Variant:
            jar = self.jar(f"build{i}", "takt")
            config = self.root / f"config{i}.properties"
            config.write_text(f"mixin.spawning={str(i == 0).lower()}", encoding="utf-8")
            return Variant(label, jar, config=config)

        return runner.Comparison(make(a, 0), make(b, 1))

    def state(self, instance: runner.Server, variant: ResolvedVariant) -> RuntimeState:
        mods = {"takt": "test"}
        if self.args.probe:
            mods["takt_benchmark_probe"] = "test"
        return RuntimeState(
            mods, {v.id: FeatureStatus(v.enabled, "config") for v in variant.overrides}
        )

    def start(self, args: runner.Benchmark, instance: runner.Server) -> Mock:
        directory = instance.directory
        target = instance.results
        assert target is not None
        (target / "bench-console.log").touch()
        self.workspaces.append(directory)
        self.started.append(target.name)
        i = 0 if target.name.endswith("-A") else 1
        with ZipFile(directory / "mods/takt.jar") as archive:
            self.assertEqual(archive.read("build"), f"build{i}".encode())
        self.assertEqual(
            (directory / "config/takt.properties").read_text(),
            f"mixin.spawning={str(i == 0).lower()}",
        )
        if self.change_inputs and len(self.started) == 1:
            for name in ("build1.jar", "config1.properties", "benchmark.jar"):
                (self.root / name).write_bytes(b"edited after launch")
        blasts = iter(self.blasts)

        def write_window(ticks: int, warmup: int) -> None:
            write_probe(directory, ticks, warmup)
            if args.workload == "mixed":
                # The bots also act between warm-up and measurement
                start = 0 if ticks == warmup else 721
                runner.write_json(
                    directory / "taktbench-actions.json",
                    {
                        "before": {m.name: start for m in Mixed.metrics},
                        "after": {m.name: start + ticks // 10 for m in Mixed.metrics},
                    },
                )
            if "tnt-waves" in args.probes:
                (directory / "taktbench-waves.csv").write_text(
                    "index,spawned,blasts\n"
                    + "".join(
                        f"{i},{13 if i % 20 == 2 else 0},{13 if i % 20 == 9 else 0}\n"
                        for i in range(ticks)
                    )
                )

        def probe(console: Mock, ticks: int, sprint: bool, *, warmup: int = 0) -> int:
            if not warmup:
                write_window(ticks, WARMUP_TICKS)
                return next(blasts)
            self.assertEqual((ticks, warmup, sprint), (52_800, 40_800, True))
            write_window(warmup, warmup)
            for suffix in ("ticks.csv", "metrics.json", "waves.csv"):
                (directory / f"taktbench-{suffix}").rename(
                    directory / f"taktbench-warmup-{suffix}"
                )
            runner.write_json(
                directory / "taktbench-boundary.json",
                {**self.before, "explosions": next(blasts)},
            )
            write_window(ticks - warmup, warmup)
            return ticks // tnt.WAVE_TICKS * (tnt.WAVE_SIZE + 1)

        self.enterContext(
            patch.object(runner, "spawn_stress", return_value=self.initial)
        )
        if args.workload == "stress":
            self.enterContext(
                patch.object(
                    runner,
                    "read_counts",
                    side_effect=[self.after]
                    if args.continuous
                    else [self.before, self.after],
                )
            )
        self.enterContext(patch.object(runner, "probe_ticks", probe))
        console = Mock(log=target / "bench-console.log")
        if args.workload == "worldgen":
            console.expect.return_value = ("", "1,234")
        return console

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

    def test_prepare_keeps_one_launcher_and_excludes_run_files(self) -> None:
        source = self.root / "source"
        (source / "mods").mkdir(parents=True)
        for file in ("eula.txt", "fabric-server-launcher.jar"):
            (source / file).touch()

        def prepare_world(args: runner.Preparation, server: runner.Server) -> None:
            directory = server.directory
            self.assertTrue((directory / "fabric-server-launcher.jar").exists())
            (directory / runner.WORLD).mkdir()
            (directory / "takt-bench-fixture.json").touch()
            (directory / "server.properties").touch()
            (directory / "tmp").mkdir()
            (directory / "tmp/native.dll").touch()
            (directory / "logs").mkdir()

        target = self.root / "destination"
        args = runner.Preparation(
            source=source, fixture=target, java=Path("java"), cpus=(0, 1, 2)
        )
        with (
            patch.object(runner, "prepare_world", prepare_world),
            patch.object(runner, "LOCAL", self.root),
        ):
            runner.prepare(args)
        self.assertEqual(
            {p.name for p in target.iterdir()},
            {
                "mods",
                "eula.txt",
                "fabric-server-launcher.jar",
                "server.properties",
                runner.WORLD,
                "takt-bench-fixture.json",
            },
        )
        self.assertFalse((source / "server.properties").exists())

    def test_matrix_freezes_every_environment_before_the_first_launch(self) -> None:
        self.change_inputs = True
        other = replace(
            self.args,
            output=self.root / "other",
            environment=Environment("second", self.args.environment.mods),
        )
        runner.run(self.args, other)
        self.assertEqual(self.started, ["01-01-A", "01-02-B", "02-01-B", "02-02-A"] * 2)

    def test_baab_keeps_builds_configs_and_replay_labels(self) -> None:
        pair = replace(self.args.comparison, order=Order.BAAB)
        runner.run(replace(self.args, comparison=pair))
        self.assertEqual(self.started, ["01-01-B", "01-02-A", "02-01-A", "02-02-B"])
        output = self.report(0)
        self.assertIn("benchmark (B A A B)", output)
        self.assertIn("Repeat #1 01-01-B -> #4 02-02-B", output)
        self.assertIn("Repeat #2 01-02-A -> #3 02-01-A", output)

    def test_control_repeats_one_variant_with_separate_replays(self) -> None:
        for order, label in ((Order.AAAA, "A"), (Order.BBBB, "B")):
            with self.subTest(order=order):
                self.results = self.root / str(order)
                self.started.clear()
                pair = replace(self.args.comparison, order=order)
                runner.run(replace(self.args, comparison=pair, output=self.results))
                self.assertEqual(
                    self.started,
                    [f"{i}-{label}" for i in ("01-01", "01-02", "02-01", "02-02")],
                )
                output = self.report(0)
                self.assertIn("TNT parity passed", output)
                self.assertIn("Single-variant control", output)
                self.assertIn(f"{label}: 4 run(s)", output)
                self.assertNotIn("2 run(s)", output)
                self.assertNotIn("Repeat #", output)

    def test_wrong_activation_stops_before_warmup(self) -> None:
        wrong = RuntimeState(
            {"takt": "test", "takt_benchmark_probe": "test"},
            {"mixin.spawning": FeatureStatus(False, "config")},
        )
        with (
            patch.object(runner.RuntimeState, "capture", return_value=wrong),
            patch.object(runner, "execute_workload") as workload,
        ):
            with self.assertRaisesRegex(ValueError, "mixin.spawning"):
                runner.run(self.args)
            workload.assert_not_called()
        self.assertFalse(any(d.exists() for d in self.workspaces))

    def test_equal_config_with_different_formatting_is_rejected(self) -> None:
        base = self.args.comparison.baseline
        other = self.root / "different.properties"
        other.write_text("# same settings\nmixin.spawning = true\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "No build or feature changes"):
            runner.Comparison(base, replace(base, name="B", config=other)).resolve()

    def test_complete_comparison(self) -> None:
        runner.run(self.args)
        self.assertEqual(self.started, ["01-01-A", "01-02-B", "02-01-B", "02-02-A"])
        for jar in self.root.glob("*.jar"):
            jar.unlink()
        self.assertEqual(self.report(0).count("2 run(s)"), 2)
        self.assertFalse(any(d.exists() for d in self.workspaces))
        for name in self.started:
            run = self.results / name
            for folder in ("mods", "config", runner.WORLD):
                self.assertFalse((run / folder).exists())

    def test_jit_windows_and_warmup_validation(self) -> None:
        runner.run(self.args)
        self.assertIn("warm-up 300 ms (last 25), measurement 100 ms", self.report(0))
        path = self.last / "taktbench-warmup-metrics.json"
        metrics = benchmark_report.read_json(path)
        runner.write_json(path, {**metrics, "jitMillis": [-1] * 12})
        self.assertIn("JIT time unavailable", self.report(0))
        for update in (
            {"jitMillis": [1]},
            {"jitIntervalTicks": 0},
            {"endEpochMillis": 9999},
        ):
            with self.subTest(update=update):
                runner.write_json(path, {**metrics, **update})
                self.assertNotIn("Per-variant medians", self.report(1))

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

    def test_unavailable_probe_fails_before_launch(self) -> None:
        with patch.object(runner.Benchmark, "probes", ("typo",)):
            with self.assertRaisesRegex(ValueError, "Unknown benchmark samples.*typo"):
                runner.run(self.args)
        self.assertEqual(self.started, [])

    def test_invalid_piston_warmup_stops_before_measurement(self) -> None:
        self.args = replace(self.args, scenario="piston-farm")
        self.initial = dict(piston_home=16, piston_pushes=0, piston_returns=0)
        self.before = dict(piston_home=16, piston_pushes=5760, piston_returns=5759)
        self.blasts = [0]
        with self.assertRaisesRegex(ValueError, "Pistons after 7200 ticks"):
            runner.run(self.args)
        self.assertEqual(len(self.started), 1)
        self.assertFalse(any(d.exists() for d in self.workspaces))

    def test_bad_burst_cannot_complete_a_run(self) -> None:
        self.blasts[-1] -= 1
        with self.assertRaisesRegex(ValueError, "repeat burst ended after 9999"):
            runner.run(self.args)
        self.assertIn("A: no complete runs", self.report(1))

    def test_wave_comparison_keeps_parity_and_skips_bursts(self) -> None:
        self.args = replace(self.args, scenario="tnt-waves")
        self.blasts = [4680, 1560]
        self.assertEqual(self.args.probes, ("explosion-seed", "tnt-waves"))
        with patch.object(tnt.Tnt, "measure_bursts") as bursts:
            runner.run(self.args)
            bursts.assert_not_called()
        self.assertTrue((self.results / "parity/A/taktbench-replay.json").is_file())
        output = self.report(0)
        self.assertIn("B: 2 run(s)", output)
        self.assertIn("setup 1.000 -> 1.000 ms", output)
        self.assertIn("blast p50 (warm tail / first half / last half)", output)
        self.assertNotIn("WARNING", output)
        (self.last / "taktbench-waves.csv").unlink()
        self.assertNotIn("Per-variant medians", self.report(1))

    def test_continuous_sprint_keeps_both_windows_and_checks_the_boundary(self) -> None:
        self.args = replace(self.args, scenario="tnt-waves", continuous=True)
        self.before, self.after = waves(2040), waves(2640)
        self.blasts = [26_520]
        runner.run(self.args)
        output = self.report(0)
        self.assertIn("12000 ticks", output)
        self.assertEqual(output.count("Continuous sprint: 1.000 ms"), 4)
        self.assertIn("waves=600 waves", output)
        path = self.last / "taktbench-warmup-metrics.json"
        metrics = benchmark_report.read_json(path)
        end = benchmark_report.integer(metrics["endEpochMillis"], "endEpochMillis")
        runner.write_json(path, {**metrics, "endEpochMillis": end - 1})
        self.assertIn("Discontinuous sprint boundary", self.report(1))

    def test_bursts_preserve_the_continuous_wave_trace(self) -> None:
        self.args = replace(self.args, scenario="tnt-bursts", continuous=True)
        self.before, self.after = waves(2040), waves(2640)
        self.blasts = [26_520] + [0, 10_000] * 4
        runner.run(self.args)
        trace = self.last / "taktbench-waves.csv"
        self.assertEqual(len(trace.read_text().splitlines()), 12_001)
        for label in ("first", "repeat", "repeat2", "repeat3"):
            burst = self.last / f"taktbench-{label}-burst.csv"
            self.assertEqual(len(burst.read_text().splitlines()), 2)
        self.assertIn("waves=600 waves", self.report(0))

    def test_continuous_sprint_rejects_missing_pushes_before_measurement(self) -> None:
        self.args = replace(self.args, scenario="tnt-waves", continuous=True)
        self.before = waves(2040)
        self.before["pushed"] -= 1
        self.blasts = [26_520]
        with self.assertRaisesRegex(ValueError, "2040 waves"):
            runner.run(self.args)

    def test_continuous_sprint_needs_a_boundary_probe(self) -> None:
        with self.assertRaisesRegex(ValueError, "TNT wave probe"):
            replace(self.args, continuous=True).validate()

    def test_drop_probe_changes_only_the_isolated_charge(self) -> None:
        def commands(scenario: str) -> list[str]:
            pack = self.root / scenario
            replace(self.args, scenario=scenario).case().write_pack(pack)
            path = pack / "data/takt_stress/function/wave.mcfunction"
            return path.read_text(encoding="utf-8").splitlines()

        scenario = replace(self.args, scenario="tnt-drops")
        self.assertEqual(scenario.probes, ("explosion-seed", "explosion-drops"))
        self.assertEqual(scenario.definition.parity, "tnt")
        self.assertFalse(scenario.definition.bursts)
        wave = commands("tnt-waves")
        index = wave.index(tnt.NETHER + "fill 658 208 7 660 210 9 netherrack")
        wave[index] = tnt.NETHER + "setblock 658 208 8 netherrack"
        self.assertEqual(commands("tnt-drops"), wave)

    def test_incomplete_waves_stop_before_bursts(self) -> None:
        self.blasts[1] -= 1
        with patch.object(tnt.Tnt, "measure_bursts") as bursts:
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
        self.args = replace(self.args, scenario="moving-drops")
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
        with self.assertRaisesRegex(ValueError, "transition"):
            validate_flow_clock((0, 7200, 9601), 7199, 2400)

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

    def test_mixed_actions_and_missing_probe(self) -> None:
        self.args = replace(self.args, scenario="mixed")
        self.blasts = [0, 0]
        with (
            patch.object(Mixed, "start"),
            patch.object(
                runner, "read_counts", side_effect=AssertionError("Late console read")
            ),
        ):
            runner.run(self.args)
            self.report(0)
        for name in self.started:
            data = benchmark_report.read_json(
                self.results / name / "taktbench-workload.json"
            )
            for key, value in (("before", 721), ("after", 961), ("delta", 240)):
                self.assertEqual(data[key], {m.name: value for m in Mixed.metrics})
        with self.assertRaisesRegex(ValueError, "probe"):
            runner.run(replace(self.args, probe=None))

    def test_generation_waits_for_the_requested_dimension(self) -> None:
        from tools.scenarios.worldgen import Region, Worldgen

        case = Worldgen()
        console = Mock()
        region = Region("minecraft:the_nether", (-12, 64), 80)
        case.setup(console, region)
        self.assertEqual(
            [call.args[0] for call in console.query.call_args_list],
            [
                "chunky world minecraft:the_nether",
                "chunky shape circle",
                "chunky center -12 64",
                "chunky radius 80",
            ],
        )
        console.expect.return_value = ("", "1,234")
        self.assertEqual(case.generate(console, region), 1234)
        pattern = console.expect.call_args.args[0]
        self.assertRegex(
            "Task finished for minecraft:the_nether. Processed: 1,234 chunks", pattern
        )
        self.assertNotRegex(
            "Task finished for minecraft:overworld. Processed: 1,234 chunks", pattern
        )

    def test_worldgen_warms_a_separate_region_before_profiling(self) -> None:
        args = replace(self.args, scenario="worldgen", probe=None, sprint=False)
        console = Mock()
        console.expect.side_effect = [("", "169"), ("", "625")]
        with (
            patch.object(runner.psutil, "Process") as process,
            patch.object(runner, "start_profiles") as profile,
        ):
            process.return_value.cpu_times.side_effect = [
                Mock(user=4.0, system=1.0),
                Mock(user=6.0, system=1.5),
            ]
            console.attach_mock(profile, "profile")
            runner.measure_worldgen(args, self.root, console, 123)
        commands = [
            call.args[0] if call[0] == "query" else call[0]
            for call in console.mock_calls
            if call[0] in ("query", "profile", "expect")
        ]
        self.assertEqual(
            commands,
            [
                "chunky world minecraft:the_nether",
                "chunky shape circle",
                "chunky center 2784 4096",
                "chunky radius 96",
                "chunky start",
                "expect",
                "chunky world minecraft:the_nether",
                "chunky shape circle",
                "chunky center 4096 4096",
                "chunky radius 192",
                "profile",
                "chunky start",
                "expect",
            ],
        )
        data = benchmark_report.read_json(self.root / "taktbench-worldgen.json")
        warmup = benchmark_report.as_object(data["warmup"], "warmup")
        self.assertEqual(warmup["processedChunks"], 169)
        self.assertEqual(data["processedChunks"], 625)
        self.assertEqual(data["startupNanos"], 123)
        self.assertEqual(data["processCpuNanos"], 2_500_000_000)

    def test_worldgen_requires_results(self) -> None:
        self.args = replace(
            self.args,
            scenario="worldgen",
            radius=8,
            center=(0, 0),
            probe=None,
            sprint=False,
            dimension="minecraft:overworld",
        )

        with patch.object(runner.psutil, "Process") as process:
            process.return_value.cpu_times.return_value = Mock(user=1.0, system=0.5)
            runner.run(self.args)
        self.assertIn("1,234", self.report(0))
        path = self.last / "taktbench-worldgen.json"
        data = benchmark_report.read_json(path)
        warmup = benchmark_report.as_object(data["warmup"], "warmup")
        self.assertEqual(warmup["center"], [1040, 0])
        self.assertEqual(data["center"], [0, 0])
        for change in ({"center": [0, 0]}, {"processedChunks": 0}):
            runner.write_json(path, {**data, "warmup": {**warmup, **change}})
            self.check_incomplete()
        runner.write_json(path, {**data, "warmup": {**warmup, "processedChunks": 5}})
        manifest = benchmark_report.read_json(self.results / "benchmark.json")
        (self.last / benchmark_report.COMPLETE).write_text(
            benchmark_report.completion(self.last, manifest), encoding="utf-8"
        )
        self.assertIn("Different work for warmupChunks", self.report(1))
        path.unlink()
        self.check_incomplete()

    def test_labels_cannot_overwrite_inputs(self) -> None:
        for labels in (("A", "a"), ("A", "probe")):
            with self.subTest(labels=labels):
                with self.assertRaises(ValueError):
                    self.variants(*labels)
                self.assertFalse(self.started)

    def test_frozen_sources(self) -> None:
        self.change_inputs = True
        runner.run(self.args)
        self.report(0)
        self.assertFalse(list(self.results.glob("inputs-*")))

    def test_corrupted_snapshot_never_reaches_a_server(self) -> None:
        copy = shutil.copy2
        for broken in (self.root / "build1.jar", self.root / "benchmark.jar"):
            with self.subTest(broken=broken):

                def corrupt(source: Path, target: Path) -> Path:
                    copied = Path(copy(source, target))
                    if source == broken:
                        copied.write_bytes(b"corrupt")
                    return copied

                with (
                    patch.object(shutil, "copy2", corrupt),
                    self.assertRaises(ValueError),
                ):
                    runner.run(replace(self.args, output=self.root / broken.stem))
                self.assertFalse(self.started)
