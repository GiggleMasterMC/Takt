"""Workload contracts for tick samples, paced scans and chunk generation"""

from abc import ABC, abstractmethod
from collections.abc import Callable, Mapping
from dataclasses import dataclass
from enum import Enum
from typing import ClassVar
from pathlib import Path

from tools.benchmark.metrics import Metric
from tools.benchmark.schedule import Order
from tools.fixtures.datapack import Datapack
from tools.server import Console


class TickMode(Enum):
    SPRINT = "sprint"
    NORMAL = "normal"
    FLEXIBLE = "flexible"
    PACED_SCAN = "paced-scan"
    COMPLETION = "completion"


@dataclass(frozen=True, slots=True)
class Snapshot:
    """Work since setup, at tick zero or the end of a sampling interval"""

    ticks: int
    counts: Mapping[str, int]
    explosions: int = 0
    interval_ticks: int = 0


class Definition(ABC):
    description: ClassVar[str] = ""
    mode: ClassVar[TickMode] = TickMode.SPRINT
    feature: ClassVar[str | None] = None
    requires: ClassVar[tuple[str, ...]] = ()
    probes: ClassVar[tuple[str, ...]] = ()
    parity: ClassVar[str | None] = None
    bursts: ClassVar[tuple[str, ...]] = ()
    metrics: ClassVar[tuple[Metric, ...]] = ()

    @classmethod
    def validate_mode(cls, sprint: bool) -> None:
        if cls.mode is TickMode.FLEXIBLE:
            return
        if sprint != (cls.mode is TickMode.SPRINT):
            mode = "sprint" if cls.mode is TickMode.SPRINT else "normal ticks"
            raise ValueError(f"{cls.__name__} requires {mode}")


class PacedScan(Definition):
    mode = TickMode.PACED_SCAN
    rate: ClassVar[int]

    @classmethod
    @abstractmethod
    def run(
        cls,
        fixture: Path,
        output: Path,
        java: Path,
        cpus: tuple[int, ...],
        rate: int,
        order: Order,
    ) -> None:
        """Run the fixed reference and candidate with the same tick pacing"""


@dataclass(frozen=True, slots=True)
class Region:
    dimension: str
    center: tuple[int, int]
    radius: int

    def warmup(self) -> "Region":
        # Leave room for neighboring chunks requested during generation
        x, z = self.center
        radius = min(self.radius, 96)
        offset = self.radius + radius + 1024
        return Region(self.dimension, (x - offset if x > 0 else x + offset, z), radius)

    def as_dict(self) -> dict[str, object]:
        return {
            "dimension": self.dimension,
            "center": list(self.center),
            "radius": self.radius,
        }


class Generation(Definition):
    mode = TickMode.COMPLETION

    @abstractmethod
    def setup(self, console: Console, region: Region) -> None:
        """Configure the region before timing"""

    @abstractmethod
    def generate(self, console: Console, region: Region) -> int:
        """Return the number of completed chunks"""


class Scenario(Definition):
    parameter: ClassVar[str | None] = None

    @classmethod
    def with_load(cls, value: int) -> "Scenario":
        raise ValueError(f"{cls.__name__} has no load parameter")

    freeze_on_sprint: ClassVar[bool] = False
    namespace: ClassVar[str] = "takt_stress"
    storage: ClassVar[str] = "work"
    pack_description: ClassVar[str] = "Takt benchmark stress ground"

    def write_pack(self, path: Path) -> None:
        self.build(Datapack(path, self.namespace, self.pack_description))

    def validate_run(
        self, initial: Snapshot, before: Snapshot, after: Snapshot, sprint: bool
    ) -> None:
        """Check progress that depends on multiple boundaries"""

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


@dataclass(frozen=True, slots=True)
class Action:
    name: str
    player: str
    objective: str


class Prepared(Scenario):
    """Build the sites once, in the fixture, before copying it into each run"""

    actions: ClassVar[tuple[Action, ...]]

    @abstractmethod
    def prepare(self, console: Console) -> None:
        """Generate sites and scoreboard objectives"""
