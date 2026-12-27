from tools.benchmark.metrics import Metric, Role, Source
from tools.fixtures.datapack import (
    ARENA_MAX,
    ARENA_MIN,
    ITEM_SPACING,
    StressSetup,
    count_entities,
)
from tools.fixtures.entities import fixed_drop
from tools.fixtures.structures import ARENA_FLOOR, fill
from tools.scenarios._arena import Arena


POSITIONS = range(ARENA_MIN, ARENA_MAX, ITEM_SPACING)


class Drops(Arena):
    description = "Stationary netherrack items spaced across the arena floor"
    expected = {"dropped_items": len(POSITIONS) ** 2}
    metrics = (Metric("dropped_items", "items", Role.WORK, Source.SNAPSHOT),)

    def populate(self, setup: StressSetup) -> None:
        setup.terrain.append(
            fill(
                ARENA_MIN,
                ARENA_FLOOR,
                ARENA_MIN,
                ARENA_MAX,
                ARENA_FLOOR,
                ARENA_MAX,
                "netherrack",
            )
        )
        setup.spawn.extend(
            fixed_drop(x, ARENA_FLOOR + 1, z, "tbs_item")
            for x in POSITIONS
            for z in POSITIONS
        )
        setup.counters.append(
            count_entities("dropped_items", "@e[type=minecraft:item,tag=tbs_item]")
        )
