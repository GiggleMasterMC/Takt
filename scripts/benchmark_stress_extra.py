"""Add storage transfer and farm drop merging to the copied test world"""

# pyright: strict

from collections.abc import Callable, Iterable


EXTRA_SCENARIOS = ("hopper-transfer", "hopper-idle", "item-merging")
HOPPER_CELLS = tuple((x, z) for x in range(-18, 22, 5) for z in range(-18, 22, 5))
HOPPER_STACKS = 24
STACK_SIZE = 64
HOPPER_STOCK = len(HOPPER_CELLS) * HOPPER_STACKS * STACK_SIZE
HOPPER_OBJECTIVE = "tbs_hopper"
HOPPER_ITEM = "minecraft:cobblestone"
MERGE_CELLS = tuple((x, z) for x in range(-10, 8, 3) for z in range(-10, 8, 3))
MERGE_OFFSETS = (0.4, 0.45, 0.5, 0.55)
MERGE_ROWS = (0.45, 0.5, 0.55)
MERGE_WAVE_TICKS = 80
MERGE_OBJECTIVE = "tbs_merge"
MERGE_SELECTOR = "@e[type=minecraft:item,tag=tbs_merge]"
FunctionWriter = Callable[[str, Iterable[str]], None]


def wanted_extra_counts(scenario: str) -> dict[str, int]:
    if scenario in ("hopper-transfer", "hopper-idle"):
        return {"hopper_cells": len(HOPPER_CELLS), "hopper_stock": HOPPER_STOCK}
    if scenario == "item-merging":
        return {"merge_cells": len(MERGE_CELLS)}
    return {}


def store_count(key: str, score: str, objective: str) -> str:
    return (
        f"execute store result storage takt_stress:work counts.{key} int 1 "
        f"run scoreboard players get #{score} {objective}"
    )


def count_container(position: str, receiver: bool) -> list[str]:
    result = [
        f"execute store result score #stack {HOPPER_OBJECTIVE} "
        f"if items block {position} container.* {HOPPER_ITEM}",
        f"scoreboard players operation #stock {HOPPER_OBJECTIVE} += #stack {HOPPER_OBJECTIVE}",
    ]
    if receiver:
        result.extend(
            [
                f"scoreboard players operation #moved {HOPPER_OBJECTIVE} += #stack {HOPPER_OBJECTIVE}",
                f"execute if score #stack {HOPPER_OBJECTIVE} matches 1.. "
                f"run scoreboard players add #receivers {HOPPER_OBJECTIVE} 1",
            ]
        )
    return result


def hopper_banks(
    idle: bool, floor: int, terrain: list[str], spawn: list[str], counters: list[str]
) -> None:
    y = floor + 1
    power = "redstone_block" if idle else "stone"
    enabled = "false" if idle else "true"
    hopper = f"minecraft:hopper[facing=east,enabled={enabled}]"
    # Each lane can transfer 1,200 items in 9,600 ticks. Leave stock for setup and probe boundaries
    contents = ",".join(
        f'{{Slot:{slot}b,id:"{HOPPER_ITEM}",count:{STACK_SIZE}}}'
        for slot in range(HOPPER_STACKS)
    )
    terrain.extend(
        [
            f"fill -20 {floor} -20 20 {floor} 20 minecraft:stone",
            f"fill -20 {y} -20 20 {y + 3} 20 minecraft:air",
        ]
    )
    spawn.append(f"scoreboard objectives add {HOPPER_OBJECTIVE} dummy")
    counters.extend(
        f"scoreboard players set #{score} {HOPPER_OBJECTIVE} 0"
        for score in ("cells", "stock", "moved", "receivers")
    )
    for x, z in HOPPER_CELLS:
        terrain.extend(
            [
                f"setblock {x - 1} {y} {z} minecraft:{power}",
                f"setblock {x + 1} {y} {z} minecraft:barrel",
                f"setblock {x} {y} {z} {hopper}",
            ]
        )
        spawn.append(f"setblock {x} {y + 1} {z} minecraft:barrel{{Items:[{contents}]}}")
        counters.append(
            f"execute if block {x} {y} {z} {hopper} "
            f"run scoreboard players add #cells {HOPPER_OBJECTIVE} 1"
        )
        counters.extend(count_container(f"{x} {y + 1} {z}", receiver=False))
        counters.extend(count_container(f"{x} {y} {z}", receiver=False))
        counters.extend(count_container(f"{x + 1} {y} {z}", receiver=True))
    counters.extend(
        [
            store_count("hopper_cells", "cells", HOPPER_OBJECTIVE),
            store_count("hopper_stock", "stock", HOPPER_OBJECTIVE),
            store_count("hopper_transferred", "moved", HOPPER_OBJECTIVE),
            store_count("hopper_receivers", "receivers", HOPPER_OBJECTIVE),
        ]
    )


def merge_waves(
    floor: int,
    terrain: list[str],
    spawn: list[str],
    counters: list[str],
    function: FunctionWriter,
) -> None:
    y = floor + 1
    terrain.extend(
        [
            f"fill -12 {floor} -12 8 {floor} 8 minecraft:stone",
            f"fill -12 {y} -12 8 {y + 3} 8 minecraft:air",
        ]
    )
    spawn.extend(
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
    function(
        "merging/wave",
        [
            *wave,
            f"scoreboard players add #spawned {MERGE_OBJECTIVE} {len(wave)}",
            f"schedule function takt_stress:merging/wave {MERGE_WAVE_TICKS}t",
        ],
    )
    function(
        "merging/sum_item",
        [
            f"execute store result score #stack {MERGE_OBJECTIVE} run data get entity @s Item.count",
            f"scoreboard players operation #units {MERGE_OBJECTIVE} += #stack {MERGE_OBJECTIVE}",
        ],
    )
    counters.extend(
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


def append_extra_scenario(
    scenario: str,
    arena_floor: int,
    terrain: list[str],
    spawn: list[str],
    counters: list[str],
    function: FunctionWriter,
) -> None:
    if scenario in ("hopper-transfer", "hopper-idle"):
        hopper_banks(scenario == "hopper-idle", arena_floor, terrain, spawn, counters)
    elif scenario == "item-merging":
        merge_waves(arena_floor, terrain, spawn, counters, function)


def validate_extra_counts(
    scenario: str,
    initial: dict[str, int],
    before: dict[str, int],
    after: dict[str, int],
    measured_ticks: int,
) -> None:
    observations = (initial, before, after)
    if scenario in ("hopper-transfer", "hopper-idle"):
        if any(
            sample["hopper_stock"] != HOPPER_STOCK
            or sample["hopper_cells"] != len(HOPPER_CELLS)
            for sample in observations
        ):
            raise ValueError(
                f"Hopper lane count or total stock changed: {observations}"
            )
        if scenario == "hopper-idle" and any(
            sample["hopper_transferred"] for sample in observations
        ):
            raise ValueError(f"Locked hopper lanes transferred items: {observations}")
        if (
            scenario == "hopper-transfer"
            and measured_ticks >= 24
            and (
                after["hopper_transferred"] <= before["hopper_transferred"]
                or after["hopper_receivers"] != len(HOPPER_CELLS)
            )
        ):
            raise ValueError(
                f"Some active hopper lanes did not transfer items: {observations}"
            )
    elif scenario == "item-merging":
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
