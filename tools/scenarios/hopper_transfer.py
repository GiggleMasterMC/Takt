from tools.benchmark.metrics import Metric, Role, Source
from tools.benchmark.scenario import Scenario, Snapshot, TickMode
from tools.fixtures.datapack import Datapack, arena
from tools.fixtures.hoppers import HopperBank
from tools.fixtures.structures import ARENA_FLOOR


class HopperTransfer(Scenario):
    description = "Active hoppers moving cobblestone between barrels"
    mode = TickMode.FLEXIBLE
    metrics = (
        Metric("hopper_cells", "hoppers", Role.WORK, Source.SNAPSHOT),
        Metric("hopper_stock", "items", Role.WORK, Source.SNAPSHOT),
        Metric("hopper_transferred", "items", Role.WORK, Source.DELTA),
        Metric("hopper_receivers", "barrels", Role.WORK, Source.SNAPSHOT),
    )
    bank = HopperBank(locked=False)

    def build(self, pack: Datapack) -> None:
        setup = arena(pack)
        self.bank.build(setup, ARENA_FLOOR)
        setup.write()

    def validate(self, sample: Snapshot) -> None:
        self.bank.validate(sample.counts)

    def validate_run(
        self, initial: Snapshot, before: Snapshot, after: Snapshot, sprint: bool
    ) -> None:
        self.bank.validate_transfer(
            before.counts, after.counts, after.ticks - before.ticks
        )
