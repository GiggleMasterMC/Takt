"""Verify fixed-order generation and the trigger's position in the tick window"""

from pathlib import Path
from tempfile import TemporaryDirectory
from time import monotonic
import unittest
from unittest.mock import Mock

from tools.benchmark.scenarios import vertical
from tools.benchmark.schedule import MEASUREMENT_TICKS, WARMUP_TICKS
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
            self.events.put((monotonic(), f"TAKT_BENCH_STARTED ticks={ticks}"))
            for suffix in vertical.PROBE_FILES:
                (self.log.parent / f"taktbench-{suffix}").write_text(str(ticks))
            if ticks == WARMUP_TICKS:
                self.events.put((monotonic(), f"TAKT_BENCH_DONE ticks={ticks}"))
        if command == vertical.TRIGGER:
            self.events.put((monotonic(), self.finish))
            self.events.put((monotonic(), f"TAKT_BENCH_DONE ticks={MEASUREMENT_TICKS}"))
            self.events.put(None)


class VerticalTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))

    def test_scans_run_once_inside_the_measured_interval(self) -> None:
        probe = Probe(self.root)
        vertical.measure(probe, self.root, rate=vertical.SCAN_TPS)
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
        vertical.write_json(
            self.root / "manifest.json",
            {
                "schedule": ["current", "setY", "setY", "current"],
                "warmupTicks": WARMUP_TICKS,
                "measureTicks": MEASUREMENT_TICKS,
            },
        )
        with self.assertRaisesRegex(ValueError, "Incomplete"):
            vertical.report(self.root)
        vertical.write_json(
            self.root / "vertical.json", [{"run": "2-setY"}, {"run": "1-current"}]
        )
        with self.assertRaisesRegex(ValueError, "reordered"):
            vertical.report(self.root)

    def test_worker_time_requires_identical_order_rng_and_blocks(self) -> None:
        reference = self.root / "reference"
        reference.mkdir()
        ordered = ["18 -1 1565912 9667 123 6673506 456"]
        ordered.extend(f"{i} 0 0 0 0 0 0" for i in range(71))
        states = [f"{i} 0 789" for i in range(44)]
        for directory in (reference, self.root):
            (directory / "ordered.txt").write_text("\n".join(ordered))
            (directory / "states.txt").write_text("\n".join(states))
        counts = self.root / "counts.txt"
        counts.write_text("1565912 0 0 0 9667 567\n")
        self.assertEqual(vertical.validate_scans(self.root, reference), 567)
        for name, changed in (
            ("ordered.txt", "\n".join(reversed(ordered))),
            ("ordered.txt", "\n".join(ordered).replace("456", "457")),
            ("states.txt", "\n".join(states).replace("789", "790")),
        ):
            file = self.root / name
            file.write_text(changed)
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, name):
                vertical.validate_scans(self.root, reference)
            file.write_bytes((reference / name).read_bytes())
        counts.write_text("1565911 0 0 0 9667 567\n")
        with self.assertRaisesRegex(ValueError, "counters"):
            vertical.validate_scans(self.root, reference)
