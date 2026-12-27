"""Generate opt-in stress scenarios for a copied test world"""

# pyright: strict

from functools import cache
from pathlib import Path

from tools.benchmark.discovery import discover
from tools.benchmark.metrics import Metric, Role, Source
from tools.benchmark.scenario import Scenario, Snapshot, TickMode
from tools.fixtures.datapack import Datapack, StressSetup, count_entities, store_count
from tools.fixtures.entities import (
    BRIDGE_HERD,
    FIRE_PEN,
    FLOCK_PEN,
    bridge_cows,
    count_stack,
    fire_animals,
    fixed_drop,
    flock,
)
from tools.fixtures.players import CarpetPlayer
from tools.fixtures.structures import (
    ARENA_FLOOR,
    BRIDGE_FLOOR,
    BRIDGE_Z,
    Region,
    bridge,
    fill,
    pen,
)

from .storage import (
    EXTRA_SCENARIOS,
    append_extra_scenario,
    validate_extra_counts,
    wanted_extra_counts,
)
from .tnt import create_tnt_pack


BUILT_INS = (
    "tnt",
    "fire",
    "flock",
    "drops",
    "moving-drops",
    "bridge",
    "bridge-drops",
    "combined",
    *EXTRA_SCENARIOS,
)


@cache
def catalog() -> dict[str, type[Scenario]]:
    return discover(reserved=(*BUILT_INS, "items", "mixed", "vertical", "worldgen"))


def scenario_names() -> tuple[str, ...]:
    return (*BUILT_INS, *catalog())


def requires_sprint(name: str | None) -> bool:
    if name and (definition := catalog().get(name)):
        return definition.mode is TickMode.SPRINT
    return name == "tnt"


def validate_mode(name: str, sprint: bool) -> None:
    if name in catalog() or name == "tnt":
        required = requires_sprint(name)
        if required != sprint:
            mode = "sprint" if required else "normal ticks"
            raise ValueError(f"{name} requires {mode}")


BRIDGE_PLAYER = CarpetPlayer("TaktTempt", 4, BRIDGE_FLOOR + 1, BRIDGE_Z)
ARENA_MIN, ARENA_MAX = -48, 48
BRIDGE_SWITCH_TICKS = 140
BRIDGE_POLL_TICKS = 10
BRIDGE_SITE_ITEMS = range(-4, 5)
ITEM_SPACING = 2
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


def has_bridge(scenario: str) -> bool:
    return scenario in ("bridge", "bridge-drops", "combined")


def wanted_counts(scenario: str) -> dict[str, int]:
    expected = wanted_extra_counts(scenario)
    if scenario in ("fire", "combined"):
        expected["fire_animals"] = FIRE_PEN.size
        expected["burning_animals"] = expected["fire_animals"]
    if scenario in ("flock", "combined"):
        expected["flock_chickens"] = FLOCK_PEN.size
    if scenario == "moving-drops":
        lanes = range(ARENA_MIN, ARENA_MAX, ITEM_SPACING)
        rows = range(ARENA_MIN, ARENA_MAX, FLOW_CHANNEL_PITCH)
        expected["dropped_items"] = len(lanes) * len(rows) * len(FLOW_BLOCKS)
        expected["item_units"] = expected["dropped_items"]
    if scenario in ("drops", "bridge-drops", "combined"):
        positions = range(ARENA_MIN, ARENA_MAX, ITEM_SPACING)
        expected["dropped_items"] = len(positions) ** 2
    if has_bridge(scenario):
        expected["bridge_cows"] = BRIDGE_HERD
    if scenario in ("bridge-drops", "combined"):
        expected["bridge_items"] = len(BRIDGE_SITE_ITEMS)
    return expected


COUNTERS = frozenset(
    {
        "bridge_crossings",
        "flow_recycled",
        "flow_elapsed",
        "hopper_transferred",
        "merge_spawned",
        "merge_collapsed",
        "waves",
        "pushed",
    }
)


def stress_metrics(scenario: str) -> tuple[Metric, ...]:
    if definition := catalog().get(scenario):
        return definition.metrics
    names = list(wanted_counts(scenario))
    if scenario == "tnt":
        names.extend(("waves", "pushed"))
    if has_bridge(scenario):
        names.extend(("bridge_crossed_cows", "bridge_crossings"))
    if scenario == "moving-drops":
        names.extend(("moving_items", "flow_recycled", "flow_elapsed"))
    if scenario.startswith("hopper-"):
        names.extend(("hopper_transferred", "hopper_receivers"))
    if scenario == "item-merging":
        names.extend(
            ("merge_spawned", "merge_units", "merge_entities", "merge_collapsed")
        )
    return tuple(
        Metric(
            name,
            "ticks" if name == "flow_elapsed" else "count",
            Role.DIAGNOSTIC if name == "moving_items" else Role.WORK,
            Source.DELTA if name in COUNTERS else Source.SNAPSHOT,
        )
        for name in names
    )


def validate_flow_clock(elapsed: tuple[int, int, int], warmup: int, ticks: int) -> None:
    # Vanilla restores the frozen state one game tick after the sprint ends
    expected = (0, warmup + 1, warmup + ticks + 2)
    if elapsed != expected:
        raise ValueError(f"Flow clock drifted: expected {expected}, got {elapsed}")
    if any(tick % FLOW_POLL_TICKS == 0 for tick in elapsed[1:]):
        raise ValueError("A return fell on an unmeasured sprint transition tick")


def validate_stress_counts(
    scenario: str,
    initial: dict[str, int],
    before: dict[str, int],
    after: dict[str, int],
    ticks: int,
    warmup: int,
    sprint: bool,
) -> None:
    if definition := catalog().get(scenario):
        validate_mode(scenario, sprint)
        if warmup <= 0 or ticks <= 0:
            raise ValueError("Both intervals must be positive")
        case = definition()
        case.validate(Snapshot(0, initial))
        case.validate(Snapshot(warmup, before))
        case.validate(Snapshot(warmup + ticks, after))
        return
    expected = wanted_counts(scenario)
    for boundary, sample in (("setup", initial), ("warm-up", before), ("end", after)):
        if any(sample.get(key) != value for key, value in expected.items()):
            raise ValueError(f"Stress {boundary} expected {expected}, got {sample}")
    if initial.keys() != before.keys() or initial.keys() != after.keys():
        raise ValueError(
            "Stress observations did not record the same counters at each boundary"
        )
    for key in COUNTERS.intersection(before):
        if not initial[key] <= before[key] <= after[key]:
            raise ValueError(f"Counter {key} went backwards")
    if scenario == "moving-drops":
        if sprint:
            validate_flow_clock(
                (
                    initial["flow_elapsed"],
                    before["flow_elapsed"],
                    after["flow_elapsed"],
                ),
                warmup,
                ticks,
            )
        if not all(
            0 < sample["moving_items"] <= sample["dropped_items"]
            for sample in (before, after)
        ):
            raise ValueError(
                f"Flowing water did not keep drops moving: {before} -> {after}"
            )
        if (
            ticks >= 2 * FLOW_POLL_TICKS
            and after["flow_recycled"] <= before["flow_recycled"]
        ):
            raise ValueError("No drops reached the end of the water channels")
    validate_extra_counts(scenario, initial, before, after, ticks)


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
    for z in range(ARENA_MIN, ARENA_MAX, FLOW_CHANNEL_PITCH):
        runout = z + FLOW_WATER_LENGTH
        end = runout + FLOW_ICE_RUNOUT - 1
        for x in range(ARENA_MIN, ARENA_MAX, ITEM_SPACING):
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
        # Count before teleporting. Relative coordinates preserve horizontal momentum across the return.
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


def count_arrival(side: str, previous_side: str, x: int, dx: int) -> str:
    return (
        f"execute as @e[tag=tbs_cow,tag={previous_side},x={x},y={BRIDGE_FLOOR + 1},z=12,dx={dx},dy=3,dz=8] "
        f"run function takt_stress:bridge/land_{side}"
    )


def create_stress_pack(pack: Path, scenario: str) -> None:
    datapack = Datapack(pack, "takt_stress", "Takt benchmark stress ground")
    if scenario == "tnt":
        create_tnt_pack(datapack)
        return
    if definition := catalog().get(scenario):
        definition().build(datapack)
        return
    function = datapack.function

    moving = scenario == "moving-drops"
    low, high = (ARENA_MIN - 1, ARENA_MAX) if moving else (ARENA_MIN, ARENA_MAX)
    region = Region(low, low, high, high)
    function("load", [region.force_load()])
    function(
        "loaded", [f"execute {region.loaded(ARENA_FLOOR)} run say TAKT_STRESS_LOADED"]
    )

    expected = wanted_counts(scenario)
    setup = StressSetup(datapack)
    if "fire_animals" in expected:
        setup.terrain.extend(pen(-48, -22, -48, -28))
        setup.spawn.extend(fire_animals())
        setup.counters.extend(
            [
                count_entities("fire_animals", "@e[tag=tbs_fire]"),
                count_entities(
                    "burning_animals", "@e[tag=tbs_fire,predicate=takt_stress:burning]"
                ),
            ]
        )
        predicate = {
            "type": "minecraft:entity_properties",
            "entity": "this",
            "predicate": {"flags": {"is_on_fire": True}},
        }
        datapack.predicate("burning", predicate)
    if "flock_chickens" in expected:
        setup.terrain.extend(pen(20, 47, -48, -24))
        setup.spawn.extend(flock())
        setup.counters.append(count_entities("flock_chickens", "@e[tag=tbs_flock]"))
    if "dropped_items" in expected:
        setup.counters.append(
            count_entities("dropped_items", "@e[type=minecraft:item,tag=tbs_item]")
        )
        if moving:
            add_flow_channels(setup)
            movement = {
                "type": "minecraft:entity_properties",
                "entity": "this",
                "predicate": {"movement": {"speed": {"min": MOVING_SPEED}}},
            }
            datapack.predicate("moving", movement)
        else:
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
            positions = range(ARENA_MIN, ARENA_MAX, ITEM_SPACING)
            setup.spawn.extend(
                fixed_drop(x, ARENA_FLOOR + 1, z, "tbs_item")
                for x in positions
                for z in positions
            )
    if has_bridge(scenario):
        setup.terrain.extend(bridge())
        setup.spawn.extend(bridge_cows())
        if scenario in ("bridge-drops", "combined"):
            setup.spawn.extend(
                fixed_drop(x, BRIDGE_FLOOR + 1, BRIDGE_Z, "tbs_bridge_item")
                for x in BRIDGE_SITE_ITEMS
            )
            setup.counters.append(
                count_entities(
                    "bridge_items", "@e[type=minecraft:item,tag=tbs_bridge_item]"
                )
            )
        setup.counters.extend(
            [
                count_entities("bridge_cows", "@e[tag=tbs_cow]"),
                count_entities(
                    "bridge_crossed_cows", "@e[tag=tbs_cow,tag=tbs_crossed]"
                ),
                store_count("bridge_crossings", "arrivals", "tbs_bridge"),
            ]
        )
        # A cow already on the bait's next side must not count as a crossing when the bait moves
        function(
            "bridge/land_east",
            [
                "tag @s remove tbs_west",
                "tag @s add tbs_crossed",
                "scoreboard players add #arrivals tbs_bridge 1",
            ],
        )
        function(
            "bridge/land_west",
            [
                "tag @s add tbs_west",
                "tag @s add tbs_crossed",
                "scoreboard players add #arrivals tbs_bridge 1",
            ],
        )
        function(
            "bridge/tick",
            [
                count_arrival("east", "tbs_west", 3, 7),
                count_arrival("west", "!tbs_west", -10, 7),
                f"schedule function takt_stress:bridge/tick {BRIDGE_POLL_TICKS}t",
            ],
        )
        for side, x in (("east", 6), ("west", -6)):
            other = "west" if side == "east" else "east"
            function(
                f"bridge/{side}",
                [
                    f"tp {BRIDGE_PLAYER.name} {x} {BRIDGE_FLOOR + 1} {BRIDGE_Z + 0.5}",
                    f"schedule function takt_stress:bridge/{other} {BRIDGE_SWITCH_TICKS}t",
                ],
            )
        function("bridge/player", [BRIDGE_PLAYER.spawn()])
        function(
            "bridge/start",
            [
                BRIDGE_PLAYER.equip("wheat"),
                "scoreboard objectives add tbs_bridge dummy",
                "scoreboard players set #arrivals tbs_bridge 0",
                "function takt_stress:bridge/east",
                "function takt_stress:bridge/tick",
                "say TAKT_STRESS_BRIDGE_STARTED",
            ],
        )
    append_extra_scenario(scenario, ARENA_FLOOR, setup)
    setup.write()
