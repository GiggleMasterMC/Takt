from tools.benchmark.metrics import Metric, Role, Source
from tools.fixtures.datapack import StressSetup
from tools.scenarios.bridge import Bridge
from tools.scenarios.drops import Drops


class BridgeDrops(Bridge):
    description = "Cows crossing an item-covered bridge above a field of drops"
    items = range(-4, 5)
    expected = {**Drops.expected, **Bridge.expected, "bridge_items": len(items)}
    metrics = (
        *Drops.metrics,
        *Bridge.metrics,
        Metric("bridge_items", "items", Role.WORK, Source.SNAPSHOT),
    )

    def populate(self, setup: StressSetup) -> None:
        Drops().populate(setup)
        super().populate(setup)
