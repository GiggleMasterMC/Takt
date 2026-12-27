"""Build arena sections in order and check fixed populations at each snapshot"""

from abc import abstractmethod
from typing import ClassVar

from tools.benchmark.scenario import Scenario, Snapshot, TickMode
from tools.fixtures.datapack import Datapack, StressSetup, arena


class Arena(Scenario):
    mode = TickMode.FLEXIBLE
    expected: ClassVar[dict[str, int]]

    def build(self, pack: Datapack) -> None:
        setup = arena(pack)
        self.populate(setup)
        setup.write()

    @abstractmethod
    def populate(self, setup: StressSetup) -> None:
        """Append terrain, spawns and counters for this section"""

    def validate(self, sample: Snapshot) -> None:
        for key, count in self.expected.items():
            if sample.counts.get(key) != count:
                raise ValueError(
                    f"Expected {key}={count} after {sample.ticks} ticks, got {sample.counts}"
                )
