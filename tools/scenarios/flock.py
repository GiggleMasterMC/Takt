from tools.benchmark.metrics import Metric, Role, Source
from tools.fixtures.datapack import StressSetup, count_entities
from tools.fixtures.entities import FLOCK_PEN, flock
from tools.fixtures.structures import pen
from tools.scenarios._arena import Arena


class Flock(Arena):
    description = "Chickens moving in a covered pen"
    expected = {"flock_chickens": FLOCK_PEN.size}
    metrics = (Metric("flock_chickens", "chickens", Role.WORK, Source.SNAPSHOT),)

    def populate(self, setup: StressSetup) -> None:
        setup.terrain.extend(pen(20, 47, -48, -24))
        setup.spawn.extend(flock())
        setup.counters.append(count_entities("flock_chickens", "@e[tag=tbs_flock]"))
