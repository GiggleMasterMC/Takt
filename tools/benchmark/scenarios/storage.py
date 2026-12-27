"""Add storage transfer and farm drop merging to the copied test world"""

# pyright: strict

from tools.fixtures.datapack import StressSetup, store_count
from tools.fixtures.entities import count_stack
from tools.fixtures.hoppers import HopperBank
from tools.fixtures.structures import Region


HOPPERS = {
    "hopper-transfer": HopperBank(locked=False),
    "hopper-idle": HopperBank(locked=True),
}
EXTRA_SCENARIOS = (*HOPPERS, "item-merging")
MERGE_CELLS = tuple((x, z) for x in range(-10, 8, 3) for z in range(-10, 8, 3))
MERGE_OFFSETS = (0.4, 0.45, 0.5, 0.55)
MERGE_ROWS = (0.45, 0.5, 0.55)
MERGE_WAVE_TICKS = 80
MERGE_OBJECTIVE = "tbs_merge"
MERGE_SELECTOR = "@e[type=minecraft:item,tag=tbs_merge]"


def wanted_extra_counts(scenario: str) -> dict[str, int]:
    if bank := HOPPERS.get(scenario):
        return bank.expected_counts()
    if scenario == "item-merging":
        return {"merge_cells": len(MERGE_CELLS)}
    return {}


def merge_waves(floor: int, setup: StressSetup) -> None:
    y = floor + 1
    setup.terrain.extend(Region(-12, -12, 8, 8).platform(floor))
    setup.spawn.extend(
        [
            f"scoreboard objectives add {MERGE_OBJECTIVE} dummy",
            f"scoreboard players set #spawned {MERGE_OBJECTIVE} 0",
            "function takt_stress:merging/wave",
        ]
    )

    # The drops land in separate clusters so distant sites cannot merge with each other
    wave = [
        f"summon minecraft:item {x + dx:.2f} {y + 0.25} {z + dz:.2f} "
        # A negative starting age extends the lifetime while keeping normal merging enabled
        '{Tags:["tbs_merge"],Motion:[0.0d,0.0d,0.0d],Age:-6000s,PickupDelay:40s,'
        'Item:{id:"minecraft:netherrack",count:1}}'
        for x, z in MERGE_CELLS
        for dx in MERGE_OFFSETS
        for dz in MERGE_ROWS
    ]
    setup.pack.function(
        "merging/wave",
        [
            *wave,
            f"scoreboard players add #spawned {MERGE_OBJECTIVE} {len(wave)}",
            f"schedule function takt_stress:merging/wave {MERGE_WAVE_TICKS}t",
        ],
    )
    setup.pack.function("merging/sum_item", count_stack(MERGE_OBJECTIVE))
    setup.counters.extend(
        [
            f"scoreboard players set #cells {MERGE_OBJECTIVE} 0",
            f"scoreboard players set #entities {MERGE_OBJECTIVE} 0",
            f"scoreboard players set #units {MERGE_OBJECTIVE} 0",
            *(
                f"execute if block {x} {floor} {z} minecraft:stone "
                f"run scoreboard players add #cells {MERGE_OBJECTIVE} 1"
                for x, z in MERGE_CELLS
            ),
            f"execute store result score #entities {MERGE_OBJECTIVE} if entity {MERGE_SELECTOR}",
            f"execute as {MERGE_SELECTOR} run function takt_stress:merging/sum_item",
            # Every spawned entity starts with one item, so the gap counts completed merges
            f"scoreboard players operation #collapsed {MERGE_OBJECTIVE} = #units {MERGE_OBJECTIVE}",
            f"scoreboard players operation #collapsed {MERGE_OBJECTIVE} -= #entities {MERGE_OBJECTIVE}",
            store_count("merge_cells", "cells", MERGE_OBJECTIVE),
            store_count("merge_spawned", "spawned", MERGE_OBJECTIVE),
            store_count("merge_units", "units", MERGE_OBJECTIVE),
            store_count("merge_entities", "entities", MERGE_OBJECTIVE),
            store_count("merge_collapsed", "collapsed", MERGE_OBJECTIVE),
        ]
    )


def append_extra_scenario(scenario: str, arena_floor: int, setup: StressSetup) -> None:
    if bank := HOPPERS.get(scenario):
        bank.build(setup, arena_floor)
    elif scenario == "item-merging":
        merge_waves(arena_floor, setup)


def validate_extra_counts(
    scenario: str,
    initial: dict[str, int],
    before: dict[str, int],
    after: dict[str, int],
    measured_ticks: int,
) -> None:
    if bank := HOPPERS.get(scenario):
        bank.validate(initial, before, after, measured_ticks)
    elif scenario == "item-merging":
        observations = (initial, before, after)
        if any(
            sample["merge_units"] != sample["merge_spawned"]
            or not 0 < sample["merge_entities"] <= sample["merge_units"]
            or sample["merge_collapsed"]
            != sample["merge_units"] - sample["merge_entities"]
            for sample in observations
        ):
            raise ValueError(f"Farm drop units were lost: {observations}")
        if measured_ticks >= 2 * MERGE_WAVE_TICKS and (
            after["merge_spawned"] <= before["merge_spawned"]
            or after["merge_collapsed"] <= before["merge_collapsed"]
        ):
            raise ValueError(
                f"Farm drop spawning or merging did not progress: {observations}"
            )
