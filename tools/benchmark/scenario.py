"""Contract for tick benchmarks backed by a generated datapack"""

from abc import ABC, abstractmethod
from collections.abc import Callable, Mapping
from dataclasses import dataclass
from enum import Enum
from typing import ClassVar
from pathlib import Path

from tools.benchmark.metrics import Metric
from tools.fixtures.datapack import Datapack
from tools.server import Console


class TickMode(Enum):
    SPRINT = "sprint"
    NORMAL = "normal"


@dataclass(frozen=True, slots=True)
class Snapshot:
    """Work since setup, at tick zero or the end of a sampling interval"""

    ticks: int
    counts: Mapping[str, int]
    explosions: int = 0
    interval_ticks: int = 0


class Scenario(ABC):
    description: ClassVar[str] = ""
    mode: ClassVar[TickMode] = TickMode.SPRINT
    feature: ClassVar[str | None] = None
    requires: ClassVar[tuple[str, ...]] = ()
    probes: ClassVar[tuple[str, ...]] = ()
    parity: ClassVar[str | None] = None
    bursts: ClassVar[tuple[str, ...]] = ()
    metrics: ClassVar[tuple[Metric, ...]] = ()

    @abstractmethod
    def build(self, pack: Datapack) -> None:
        """Define load, loaded, build, spawn and counts functions"""

    def start(self, console: Console) -> None:
        """Optional commands after spawn, before the initial snapshot"""

    @abstractmethod
    def validate(self, sample: Snapshot) -> None:
        """Reject invalid work at setup, after warm-up and after measurement"""

    def measure_bursts(
        self,
        console: Console,
        directory: Path,
        warmup: Snapshot,
        measurement: Snapshot,
        sprint: Callable[[int], int],
    ) -> dict[str, int]:
        raise NotImplementedError("Burst labels require a measurement hook")
