from tools.benchmark.scenario import Scenario, Snapshot
from tools.benchmark.scenarios.pack import Datapack
from tools.fixtures.pistons import COUNTERS, PistonLayout


class Pistons(Scenario):
    description = "Sticky pistons moving individual concrete blocks"
    feature = "mixin.pistonmovement"
    counters = COUNTERS
    layout = PistonLayout()

    def build(self, pack: Datapack) -> None:
        self.layout.build(pack)

    def validate(self, sample: Snapshot) -> None:
        self.layout.validate(sample)
