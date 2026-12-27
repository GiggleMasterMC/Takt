from tools.benchmark.metrics import Metric, Role, Source
from tools.benchmark.scenario import Scenario, Snapshot, TickMode
from tools.fixtures.datapack import Datapack, arena, store_count
from tools.fixtures.entities import count_stack
from tools.fixtures.structures import ARENA_FLOOR, Region


MERGE_CELLS = tuple((x, z) for x in range(-10, 8, 3) for z in range(-10, 8, 3))
MERGE_OFFSETS = (0.4, 0.45, 0.5, 0.55)
MERGE_ROWS = (0.45, 0.5, 0.55)
MERGE_WAVE_TICKS = 80
MERGE_OBJECTIVE = "tbs_merge"
MERGE_SELECTOR = "@e[type=minecraft:item,tag=tbs_merge]"


class ItemMerging(Scenario):
    description = "Waves of single netherrack drops merging in separate cells"
    mode = TickMode.FLEXIBLE
    metrics = (
        Metric("merge_cells", "cells", Role.WORK, Source.SNAPSHOT),
        Metric("merge_spawned", "items", Role.WORK, Source.DELTA),
        Metric("merge_units", "items", Role.WORK, Source.SNAPSHOT),
        Metric("merge_entities", "entities", Role.WORK, Source.SNAPSHOT),
        Metric("merge_collapsed", "entities", Role.WORK, Source.DELTA),
    )

    def build(self, pack: Datapack) -> None:
        setup = arena(pack)
        floor = ARENA_FLOOR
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
        pack.function(
            "merging/wave",
            [
                *wave,
                f"scoreboard players add #spawned {MERGE_OBJECTIVE} {len(wave)}",
                f"schedule function takt_stress:merging/wave {MERGE_WAVE_TICKS}t",
            ],
        )
        pack.function("merging/sum_item", count_stack(MERGE_OBJECTIVE))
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
        setup.write()

    def validate(self, sample: Snapshot) -> None:
        counts = sample.counts
        if counts.get("merge_cells") != len(MERGE_CELLS):
            raise ValueError(f"Expected {len(MERGE_CELLS)} merge cells, got {counts}")
        units = counts["merge_units"]
        entities = counts["merge_entities"]
        if (
            units != counts["merge_spawned"]
            or not 0 < entities <= units
            or counts["merge_collapsed"] != units - entities
        ):
            raise ValueError(f"Farm drop units were lost: {counts}")

    def validate_run(
        self, initial: Snapshot, before: Snapshot, after: Snapshot, sprint: bool
    ) -> None:
        if after.ticks - before.ticks >= 2 * MERGE_WAVE_TICKS and (
            after.counts["merge_spawned"] <= before.counts["merge_spawned"]
            or after.counts["merge_collapsed"] <= before.counts["merge_collapsed"]
        ):
            raise ValueError(
                f"Farm drop spawning or merging did not progress: {before.counts} -> {after.counts}"
            )
