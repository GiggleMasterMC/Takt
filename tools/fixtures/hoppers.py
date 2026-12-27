"""Build the same 64 east-facing hopper lanes with or without redstone power"""

from collections.abc import Mapping
from dataclasses import dataclass

from tools.fixtures.datapack import StressSetup, store_count
from tools.fixtures.structures import Region


CELLS = tuple((x, z) for x in range(-18, 22, 5) for z in range(-18, 22, 5))
STACKS = 24
STACK_SIZE = 64
STOCK = len(CELLS) * STACKS * STACK_SIZE
OBJECTIVE = "tbs_hopper"
ITEM = "minecraft:cobblestone"
MIN_TRANSFER_TICKS = 24


def count_container(position: str, receiver: bool) -> list[str]:
    result = [
        f"execute store result score #stack {OBJECTIVE} "
        f"if items block {position} container.* {ITEM}",
        f"scoreboard players operation #stock {OBJECTIVE} += #stack {OBJECTIVE}",
    ]
    if receiver:
        result.extend(
            [
                f"scoreboard players operation #moved {OBJECTIVE} += #stack {OBJECTIVE}",
                f"execute if score #stack {OBJECTIVE} matches 1.. "
                f"run scoreboard players add #receivers {OBJECTIVE} 1",
            ]
        )
    return result


@dataclass(frozen=True, slots=True, kw_only=True)
class HopperBank:
    locked: bool

    def expected_counts(self) -> dict[str, int]:
        return {"hopper_cells": len(CELLS), "hopper_stock": STOCK}

    def build(self, setup: StressSetup, floor: int) -> None:
        y = floor + 1
        power = "redstone_block" if self.locked else "stone"
        enabled = "false" if self.locked else "true"
        hopper = f"minecraft:hopper[facing=east,enabled={enabled}]"
        # Each lane can transfer 1,200 items in 9,600 ticks. Leave stock for setup and probe boundaries
        contents = ",".join(
            f'{{Slot:{slot}b,id:"{ITEM}",count:{STACK_SIZE}}}' for slot in range(STACKS)
        )
        setup.terrain.extend(Region(-20, -20, 20, 20).platform(floor))
        setup.spawn.append(f"scoreboard objectives add {OBJECTIVE} dummy")
        setup.counters.extend(
            f"scoreboard players set #{score} {OBJECTIVE} 0"
            for score in ("cells", "stock", "moved", "receivers")
        )
        for x, z in CELLS:
            setup.terrain.extend(
                [
                    f"setblock {x - 1} {y} {z} minecraft:{power}",
                    f"setblock {x + 1} {y} {z} minecraft:barrel",
                    f"setblock {x} {y} {z} {hopper}",
                ]
            )
            setup.spawn.append(
                f"setblock {x} {y + 1} {z} minecraft:barrel{{Items:[{contents}]}}"
            )
            setup.counters.append(
                f"execute if block {x} {y} {z} {hopper} "
                f"run scoreboard players add #cells {OBJECTIVE} 1"
            )
            setup.counters.extend(count_container(f"{x} {y + 1} {z}", receiver=False))
            setup.counters.extend(count_container(f"{x} {y} {z}", receiver=False))
            setup.counters.extend(count_container(f"{x + 1} {y} {z}", receiver=True))
        setup.counters.extend(
            [
                store_count("hopper_cells", "cells", OBJECTIVE),
                store_count("hopper_stock", "stock", OBJECTIVE),
                store_count("hopper_transferred", "moved", OBJECTIVE),
                store_count("hopper_receivers", "receivers", OBJECTIVE),
            ]
        )

    def validate(
        self,
        initial: Mapping[str, int],
        before: Mapping[str, int],
        after: Mapping[str, int],
        measured_ticks: int,
    ) -> None:
        observations = (initial, before, after)
        expected = self.expected_counts()
        for sample in observations:
            if any(sample.get(key) != value for key, value in expected.items()):
                raise ValueError(f"Hopper lane count or total stock changed: {sample}")
            if "hopper_transferred" not in sample or "hopper_receivers" not in sample:
                raise ValueError(f"Missing hopper transfer counts: {sample}")
        if self.locked:
            if any(
                sample["hopper_transferred"] or sample["hopper_receivers"]
                for sample in observations
            ):
                raise ValueError(
                    f"Locked hopper lanes transferred items: {observations}"
                )
            return
        if measured_ticks >= MIN_TRANSFER_TICKS and (
            after["hopper_transferred"] <= before["hopper_transferred"]
            or after["hopper_receivers"] != len(CELLS)
        ):
            raise ValueError(
                f"Some active hopper lanes did not transfer items: {observations}"
            )
