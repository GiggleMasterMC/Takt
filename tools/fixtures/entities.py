"""Spawn populations in a fixed order and count item units independently of entity merges"""

from collections.abc import Iterator
from dataclasses import dataclass

from tools.fixtures.structures import BRIDGE_FLOOR, BRIDGE_Z, PEN_FLOOR


BRIDGE_HERD = 12
FIRE_LIFETIME = 12_000
# Fixed populations must survive setup, both intervals and the probe's arming ticks
NO_PICKUP_OR_MERGE = 32767
UNLIMITED_ITEM_AGE = -32_768


@dataclass(frozen=True, slots=True)
class MobGrid:
    x: float
    z: float
    rows: int
    columns: int

    @property
    def size(self) -> int:
        return self.rows * self.columns

    def summon(self, mob: str, y: int, nbt: str) -> Iterator[str]:
        for row in range(self.rows):
            for column in range(self.columns):
                yield f"summon minecraft:{mob} {self.x + column} {y} {self.z + row} {nbt}"


FIRE_PEN = MobGrid(-46.5, -46.5, rows=15, columns=16)
FLOCK_PEN = MobGrid(23.5, -46.5, rows=20, columns=16)


def fire_animals() -> Iterator[str]:
    # Regeneration keeps ordinary fire damage active without exhausting the herd mid-run
    return FIRE_PEN.summon(
        "sheep",
        PEN_FLOOR + 1,
        f'{{Tags:["tbs_fire"],Fire:{FIRE_LIFETIME}s,PersistenceRequired:1b,'
        f'active_effects:[{{id:"minecraft:regeneration",amplifier:2b,duration:{FIRE_LIFETIME},'
        "show_particles:0b,show_icon:0b}]}",
    )


def flock() -> Iterator[str]:
    return FLOCK_PEN.summon(
        "chicken", PEN_FLOOR + 1, '{Tags:["tbs_flock"],PersistenceRequired:1b}'
    )


def grazing_animals(x: int, y: int) -> Iterator[str]:
    for index in range(24):
        mob = "sheep" if index % 2 else "cow"
        yield (
            f"summon minecraft:{mob} {x + index % 4} {y} {3 + index // 4 * 3} "
            "{PersistenceRequired:1b}"
        )


def bridge_cows() -> Iterator[str]:
    for index in range(BRIDGE_HERD):
        # All starting cells are within the vanilla wheat temptation range of the eastern bait
        x = -3.9 + (index % 4) * 0.2
        z = BRIDGE_Z - 1 + index // 4
        yield (
            f"summon minecraft:cow {x:.1f} {BRIDGE_FLOOR + 1} {z + 0.5} "
            '{Tags:["tbs_cow","tbs_west"],PersistenceRequired:1b}'
        )


def fixed_drop(x: int, y: int, z: int, tag: str, block: str = "netherrack") -> str:
    return (
        f"summon minecraft:item {x + 0.5} {y} {z + 0.5} "
        f'{{Tags:["{tag}"],Age:{UNLIMITED_ITEM_AGE}s,PickupDelay:{NO_PICKUP_OR_MERGE}s,'
        f'Item:{{id:"minecraft:{block}",count:1}}}}'
    )


def count_stack(objective: str) -> list[str]:
    return [
        f"execute store result score #stack {objective} run data get entity @s Item.count",
        f"scoreboard players operation #units {objective} += #stack {objective}",
    ]
