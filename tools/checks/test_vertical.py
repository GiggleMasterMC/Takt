"""Verify fixed-order generation and the trigger's position in the tick window"""

from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from time import perf_counter
import unittest
from unittest.mock import Mock

from tools.analysis.vertical import report, summarize, validate_scans
from tools.benchmark.discovery import scenario_type
from tools.benchmark.inputs import digest, write_json
from tools.benchmark.metrics import describe
from tools.benchmark.scenario import TickMode
from tools.benchmark.schedule import MEASUREMENT_TICKS, WARMUP_TICKS
from tools.scenarios import vertical
from tools.server import Console
from tools.server.config import LOCAL


class Probe(Console):
    def __init__(self, directory: Path, finish: str = "SCAN_END 72"):
        super().__init__(Mock(), directory / "console.log")
        self.log.touch()
        self.finish = finish
        self.commands: list[str] = []

    def send(self, command: str) -> None:
        self.commands.append(command)
        if command.startswith("taktbench"):
            ticks = int(command.split()[-1])
            self.events.put((perf_counter(), f"TAKT_BENCH_STARTED ticks={ticks}"))
            for suffix in vertical.PROBE_FILES:
                (self.log.parent / f"taktbench-{suffix}").write_text(str(ticks))
            if ticks == WARMUP_TICKS:
                self.events.put((perf_counter(), f"TAKT_BENCH_DONE ticks={ticks}"))
        if command == vertical.TRIGGER:
            self.events.put((perf_counter(), self.finish))
            self.events.put(
                (perf_counter(), f"TAKT_BENCH_DONE ticks={MEASUREMENT_TICKS}")
            )
            self.events.put(None)


class VerticalTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))

    def test_scans_run_once_inside_the_measured_interval(self) -> None:
        self.assertIs(scenario_type(vertical), vertical.Vertical)
        self.assertIs(vertical.Vertical.mode, TickMode.PACED_SCAN)
        probe = Probe(self.root)
        vertical.measure(probe, self.root, rate=vertical.Vertical.rate)
        self.assertEqual(
            probe.commands,
            [
                "tick rate 200",
                "gamerule spawn_mobs false",
                "taktbench start 7200",
                "taktbench start 2400",
                vertical.TRIGGER,
            ],
        )
        self.assertEqual((self.root / "taktbench-warmup-ticks.csv").read_text(), "7200")
        self.assertEqual((self.root / "taktbench-ticks.csv").read_text(), "2400")

    def test_late_partial_and_early_scans_are_rejected(self) -> None:
        for finish in ("TAKT_BENCH_DONE ticks=2400", "SCAN_END 71"):
            directory = self.root / finish
            directory.mkdir()
            with (
                self.subTest(finish=finish),
                self.assertRaisesRegex(ValueError, "generation"),
            ):
                vertical.measure(Probe(directory, finish), directory, rate=20)
        probe = Probe(self.root)
        probe.log.write_text("SCAN_END 72")
        with self.assertRaisesRegex(ValueError, "before"):
            vertical.measure(probe, self.root, rate=20)
        self.assertNotIn(vertical.TRIGGER, probe.commands)

    def test_incomplete_or_reordered_report_is_rejected(self) -> None:
        write_json(
            self.root / "manifest.json",
            {
                "schedule": ["current", "setY", "setY", "current"],
                "warmupTicks": WARMUP_TICKS,
                "measureTicks": MEASUREMENT_TICKS,
            },
        )
        with self.assertRaisesRegex(ValueError, "Incomplete"):
            report(self.root)
        write_json(
            self.root / "vertical.json", [{"run": "2-setY"}, {"run": "1-current"}]
        )
        with self.assertRaisesRegex(ValueError, "reordered"):
            report(self.root)

    def scans(self, directory: Path) -> dict[str, str]:
        (directory / "bench-console.log").write_text("SCAN_END 72\n")
        ordered = ["18 -1 1565912 9667 123 6673506 456"]
        ordered.extend(f"{i} 0 0 0 0 0 0" for i in range(71))
        states = [f"{i} 0 789" for i in range(44)]
        (directory / "ordered.txt").write_text("\n".join(ordered))
        (directory / "states.txt").write_text("\n".join(states))
        (directory / "counts.txt").write_text("1565912 0 0 0 9667 567\n")
        return {
            name: digest(directory / name) for name in ("ordered.txt", "states.txt")
        }

    def test_failed_template_rejects_matching_scan_hashes(self) -> None:
        reference = self.scans(self.root)
        (self.root / "bench-console.log").write_text(
            "[c2me-worker-0/ERROR]: Couldn't load structure test:tower\nSCAN_END 72\n"
        )
        with self.assertRaisesRegex(ValueError, "test:tower"):
            validate_scans(self.root, reference)

    def test_worker_time_requires_identical_order_rng_and_blocks(self) -> None:
        reference = self.scans(self.root)
        ordered = (self.root / "ordered.txt").read_text()
        states = (self.root / "states.txt").read_text()
        self.assertEqual(validate_scans(self.root, reference)["workerMs"], 567 / 1e6)
        for name, changed in (
            ("ordered.txt", "\n".join(reversed(ordered.splitlines()))),
            ("ordered.txt", ordered.replace("123", "124")),
            ("ordered.txt", ordered.replace("456", "457")),
            ("states.txt", states.replace("789", "790")),
        ):
            file = self.root / name
            original = file.read_bytes()
            file.write_text(changed)
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, name):
                validate_scans(self.root, reference)
            file.write_bytes(original)
        for line in ("1565911 0 0 0 9667 567", "1565912 0 0 0 9667 -1", "1565912"):
            (self.root / "counts.txt").write_text(line)
            with (
                self.subTest(line=line),
                self.assertRaisesRegex(ValueError, "counters"),
            ):
                validate_scans(self.root, reference)

    def test_saved_report_rechecks_raw_data_without_importing_scenarios(self) -> None:
        schedule = ["setY", "current", "current", "setY"]
        rows: list[dict[str, object]] = []
        reference = self.scans(self.root)
        write_json(
            self.root / "manifest.json",
            {
                "schedule": schedule,
                "warmupTicks": WARMUP_TICKS,
                "measureTicks": MEASUREMENT_TICKS,
                "targetTps": 20,
                "inputs": reference,
                "metrics": describe(vertical.Vertical.metrics),
            },
        )
        for index, variant in enumerate(schedule, 1):
            run = self.root / f"{index}-{variant}"
            run.mkdir()
            self.scans(run)
            for prefix, start, ticks in (
                ("taktbench-warmup", 0, WARMUP_TICKS),
                ("taktbench", WARMUP_TICKS, MEASUREMENT_TICKS),
            ):
                write_json(
                    run / f"{prefix}-metrics.json",
                    {
                        "ticks": ticks,
                        "startEpochMillis": start,
                        "endEpochMillis": start + ticks,
                        "wallNanos": ticks * 1_000_000,
                        "processCpuNanos": 1,
                        "serverAllocatedBytes": 1,
                        "processAllocatedBytes": 1,
                        "gcCollections": 0,
                        "gcMillis": 0,
                        "serverCpuNanos": 1,
                    },
                )
                (run / f"{prefix}-ticks.csv").write_text(
                    "tick,nanos,startEpochNanos\n"
                    + "".join(
                        f"{i},{index},{i * 1_000_000}\n"
                        for i in range(start, start + ticks)
                    )
                )
            rows.append(summarize(run, reference))
        write_json(self.root / "vertical.json", rows)
        result = subprocess.run(
            [
                sys.executable,
                "-c",
                "import sys; from tools.__main__ import main; "
                "assert main(['report', sys.argv[1]]) == 0; "
                "assert not any(m.startswith('tools.scenarios') for m in sys.modules)",
                self.root,
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("Repeat #1 1-setY -> #4 4-setY", result.stdout)
        self.assertIn("9667 placements", result.stdout)
        rows[3]["wallMs"] = 0
        write_json(self.root / "vertical.json", rows)
        with self.assertRaisesRegex(ValueError, "metrics"):
            report(self.root)
        (self.root / "4-setY/states.txt").write_text("changed")
        with self.assertRaisesRegex(ValueError, "states.txt"):
            report(self.root)
