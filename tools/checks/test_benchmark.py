"""Exercise the local benchmark protocol without starting Minecraft"""

from contextlib import redirect_stderr, redirect_stdout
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
from tools.scenarios.moving_drops import validate_flow_clock
from tools.scenarios.mixed import Mixed
from tools.environment import Environment, ModSelection
from tools.takt import FeatureStatus, RuntimeState
from tools.variant import Variant, ResolvedVariant
from tools.scenarios import tnt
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

        def probe(console: Mock, ticks: int, sprint: bool) -> int:
            write_probe(directory, ticks)
            return next(blasts)

        self.enterContext(
            patch.object(runner, "spawn_stress", return_value=self.initial)
        )
        if args.workload == "stress":
            self.enterContext(
                patch.object(
                    runner, "read_counts", side_effect=[self.before, self.after]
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
        self.assertIn("B: 2 run(s)", self.report(0))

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
        start = {metric.name: 0 for metric in Mixed.metrics}
        end = dict.fromkeys(start, 1)
        with (
            patch.object(Mixed, "start"),
            patch.object(runner, "read_counts", side_effect=[start, end] * 5),
            patch.object(runner, "sleep"),
        ):
            runner.run(self.args)
            self.report(0)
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

        with patch.object(runner, "sleep") as warmup:
            runner.run(self.args)
            self.assertEqual(
                [call.args for call in warmup.call_args_list], [(360,)] * 4
            )
        self.assertIn("1,234", self.report(0))
        (self.last / "taktbench-worldgen.json").unlink()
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
