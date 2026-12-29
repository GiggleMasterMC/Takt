"""Compare the complete TNT path with the same wave and burst inputs"""

from collections.abc import Callable
from pathlib import Path

from tools.benchmark.scenario import Snapshot
from tools.scenarios.tnt import Tnt
from tools.scenarios.tnt_waves import TntWaves
from tools.server import Console


class TntBursts(Tnt):
    description = (
        "13-TNT waves followed by a cold burst and three loaded bursts of 10,000 TNT"
    )
    probes = TntWaves.probes
    bursts = ("first", "repeat", "repeat2", "repeat3")

    def measure_bursts(
        self,
        console: Console,
        directory: Path,
        warmup: Snapshot,
        measurement: Snapshot,
        sprint: Callable[[int], int],
    ) -> dict[str, int]:
        # The probe replaces the wave trace on every sprint, including setup ticks
        trace = directory / "taktbench-waves.csv"
        waves = trace.read_bytes()
        labels = iter(self.bursts)

        def capture(ticks: int) -> int:
            explosions = sprint(ticks)
            if ticks == 1:
                trace.replace(directory / f"taktbench-{next(labels)}-burst.csv")
            return explosions

        try:
            return super().measure_bursts(
                console, directory, warmup, measurement, capture
            )
        finally:
            trace.write_bytes(waves)
