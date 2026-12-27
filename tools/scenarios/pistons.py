from tools.benchmark.metrics import Metric, Role, Source
from tools.benchmark.scenario import Scenario, Snapshot
from tools.fixtures.datapack import Datapack
from tools.fixtures.pistons import PistonLayout


class Pistons(Scenario):
    description = "Sticky pistons moving individual concrete blocks"
    feature = "mixin.pistonmovement"
    metrics = (
        Metric("piston_home", "lanes", Role.WORK, Source.SNAPSHOT),
        Metric("piston_pushes", "strokes", Role.WORK, Source.DELTA),
        Metric("piston_returns", "strokes", Role.WORK, Source.DELTA),
    )
    layout = PistonLayout()

    def build(self, pack: Datapack) -> None:
        self.layout.build(pack)

    def validate(self, sample: Snapshot) -> None:
        self.layout.validate(sample)
