from tools.fixtures.datapack import StressSetup
from tools.scenarios.bridge_drops import BridgeDrops
from tools.scenarios.fire import Fire
from tools.scenarios.flock import Flock


class Combined(BridgeDrops):
    description = "Burning sheep, chickens, dropped items and a cattle crossing"
    expected = {**Fire.expected, **Flock.expected, **BridgeDrops.expected}
    metrics = (*Fire.metrics, *Flock.metrics, *BridgeDrops.metrics)

    def populate(self, setup: StressSetup) -> None:
        Fire().populate(setup)
        Flock().populate(setup)
        super().populate(setup)
