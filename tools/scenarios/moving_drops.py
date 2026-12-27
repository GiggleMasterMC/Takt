from tools.benchmark.metrics import Metric, Role, Source
from tools.benchmark.scenario import Scenario, Snapshot, TickMode
from tools.fixtures.datapack import (
    ARENA_MAX,
    ARENA_MIN,
    ITEM_SPACING,
    Datapack,
    StressSetup,
    arena,
    count_entities,
    store_count,
)
from tools.fixtures.entities import count_stack, fixed_drop
from tools.fixtures.structures import ARENA_FLOOR, fill
from tools.server import Console


FLOW_CHANNEL_PITCH = 16
FLOW_WATER_LENGTH = 8
FLOW_ICE_RUNOUT = 3
FLOW_POLL_TICKS = 5
# Vanilla's movement predicate takes blocks per second
MOVING_SPEED = 0.1
# Each lane carries the same eight kinds of blocks
FLOW_BLOCKS = (
    "netherrack",
    "cobblestone",
    "gravel",
    "basalt",
    "blackstone",
    "soul_soil",
    "granite",
    "dirt",
)
FLOW_LANES = range(ARENA_MIN, ARENA_MAX, ITEM_SPACING)
FLOW_ROWS = range(ARENA_MIN, ARENA_MAX, FLOW_CHANNEL_PITCH)
FLOW_ITEMS = len(FLOW_LANES) * len(FLOW_ROWS) * len(FLOW_BLOCKS)


class MovingDrops(Scenario):
    description = "Water channels with an ice runout and recirculating block items"
    mode = TickMode.FLEXIBLE
    freeze_on_sprint = True
    metrics = (
        Metric("dropped_items", "entities", Role.WORK, Source.SNAPSHOT),
        Metric("item_units", "items", Role.WORK, Source.SNAPSHOT),
        Metric("moving_items", "entities", Role.DIAGNOSTIC, Source.SNAPSHOT),
        Metric("flow_recycled", "returns", Role.WORK, Source.DELTA),
        Metric("flow_elapsed", "ticks", Role.WORK, Source.DELTA),
    )

    def build(self, pack: Datapack) -> None:
        setup = arena(pack, margin=1)
        setup.counters.append(
            count_entities("dropped_items", "@e[type=minecraft:item,tag=tbs_item]")
        )
        add_flow_channels(setup)
        pack.predicate(
            "moving",
            {
                "type": "minecraft:entity_properties",
                "entity": "this",
                "predicate": {"movement": {"speed": {"min": MOVING_SPEED}}},
            },
        )
        setup.write()

    def start(self, console: Console) -> None:
        console.send(
            "execute in minecraft:overworld run function takt_stress:flow/start"
        )

    def validate(self, sample: Snapshot) -> None:
        counts = sample.counts
        if (
            counts.get("dropped_items") != FLOW_ITEMS
            or counts.get("item_units") != FLOW_ITEMS
        ):
            raise ValueError(
                f"Expected {FLOW_ITEMS} single drops in the channels, got {counts}"
            )
        if sample.ticks and not 0 < counts["moving_items"] <= FLOW_ITEMS:
            raise ValueError(f"Flowing water did not keep drops moving: {counts}")

    def validate_run(
        self, initial: Snapshot, before: Snapshot, after: Snapshot, sprint: bool
    ) -> None:
        ticks = after.ticks - before.ticks
        if sprint:
            validate_flow_clock(
                (
                    initial.counts["flow_elapsed"],
                    before.counts["flow_elapsed"],
                    after.counts["flow_elapsed"],
                ),
                before.ticks,
                ticks,
            )
        if (
            ticks >= 2 * FLOW_POLL_TICKS
            and after.counts["flow_recycled"] <= before.counts["flow_recycled"]
        ):
            raise ValueError("No drops reached the end of the water channels")


def validate_flow_clock(elapsed: tuple[int, int, int], warmup: int, ticks: int) -> None:
    # Vanilla restores the frozen state one game tick after the sprint ends
    expected = (0, warmup + 1, warmup + ticks + 2)
    if elapsed != expected:
        raise ValueError(f"Flow clock drifted: expected {expected}, got {elapsed}")
    if any(tick % FLOW_POLL_TICKS == 0 for tick in elapsed[1:]):
        raise ValueError("A return fell on an unmeasured sprint transition tick")


def add_flow_channels(setup: StressSetup) -> None:
    y = ARENA_FLOOR + 1
    west_wall = ARENA_MIN - 1
    setup.terrain.extend(
        [
            fill(west_wall, y, ARENA_MIN - 1, ARENA_MAX, y + 1, ARENA_MAX, "glass"),
            fill(
                ARENA_MIN,
                ARENA_FLOOR,
                ARENA_MIN,
                ARENA_MAX,
                ARENA_FLOOR,
                ARENA_MAX,
                "packed_ice",
            ),
        ]
    )
    recycle: list[str] = []
    for z in FLOW_ROWS:
        runout = z + FLOW_WATER_LENGTH
        end = runout + FLOW_ICE_RUNOUT - 1
        for x in FLOW_LANES:
            # Eight water cells and three dry ice cells inside a one-block-wide channel
            setup.terrain.extend(
                [
                    fill(x, y, z, x, y + 1, end, "air"),
                    f"setblock {x} {y} {z} minecraft:water",
                ]
            )
            setup.spawn.extend(
                fixed_drop(x, y, z + index, "tbs_item", block)
                for index, block in enumerate(FLOW_BLOCKS)
            )
        # Return only drops that reached the ice runout. The simulator still supplies all in-channel motion
        arrivals = (
            f"@e[type=minecraft:item,tag=tbs_item,x={ARENA_MIN},y={y},z={runout},"
            f"dx={ARENA_MAX - ARENA_MIN},dy=2,dz={FLOW_ICE_RUNOUT - 1}]"
        )
        # Count before teleporting. Relative coordinates preserve horizontal momentum across the return
        recycle.extend(
            [
                f"execute store result score #batch tbs_flow if entity {arrivals}",
                f"execute as {arrivals} at @s positioned ~ {y} {z + 0.5} run tp @s ~ ~ ~",
                "scoreboard players operation #recycled tbs_flow += #batch tbs_flow",
            ]
        )
    setup.pack.function(
        "flow/start",
        [
            "scoreboard objectives add tbs_flow dummy",
            "scoreboard players set #recycled tbs_flow 0",
            "execute store result score #start tbs_flow run time query gametime",
            f"schedule function takt_stress:flow/tick {FLOW_POLL_TICKS}t",
        ],
    )
    setup.pack.function(
        "flow/tick",
        [*recycle, f"schedule function takt_stress:flow/tick {FLOW_POLL_TICKS}t"],
    )
    setup.pack.function("flow/count_unit", count_stack("tbs_flow"))
    setup.counters.extend(
        [
            count_entities(
                "moving_items",
                "@e[type=minecraft:item,tag=tbs_item,predicate=takt_stress:moving]",
            ),
            "scoreboard players set #units tbs_flow 0",
            "execute as @e[type=minecraft:item,tag=tbs_item] run function takt_stress:flow/count_unit",
            store_count("item_units", "units", "tbs_flow"),
            store_count("flow_recycled", "recycled", "tbs_flow"),
            "execute store result score #elapsed tbs_flow run time query gametime",
            "scoreboard players operation #elapsed tbs_flow -= #start tbs_flow",
            store_count("flow_elapsed", "elapsed", "tbs_flow"),
        ]
    )
