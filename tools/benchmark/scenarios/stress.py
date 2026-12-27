"""Generate opt-in stress scenarios for a copied test world"""

# pyright: strict

from collections.abc import Callable, Iterable
from functools import cache
from pathlib import Path

from tools.benchmark.discovery import discover
from tools.benchmark.scenario import Scenario, Snapshot, TickMode

from .storage import (
    EXTRA_SCENARIOS,
    append_extra_scenario,
    validate_extra_counts,
    wanted_extra_counts,
)
from .pack import Datapack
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


BRIDGE_PLAYER = "TaktTempt"
ARENA_MIN, ARENA_MAX = -48, 48
# The mixed benchmark pads are at Y=210. These arenas reuse the prepared chunks above them
ARENA_FLOOR = 272
PEN_FLOOR = ARENA_FLOOR + 4
PEN_ROOF = PEN_FLOOR + 5
BRIDGE_Z = 16
BRIDGE_FLOOR = PEN_FLOOR
BRIDGE_SWITCH_TICKS = 140
BRIDGE_POLL_TICKS = 10
BRIDGE_SITE_ITEMS = range(-4, 5)
FIRE_ROWS, FIRE_COLUMNS = 15, 16
FLOCK_ROWS, FLOCK_COLUMNS = 20, 16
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
BRIDGE_HERD = 12
# Vanilla's special pickup delay disables both pickup and merging for fixed-population scenarios
NO_PICKUP_OR_MERGE = 32767
# Leave room for setup, command handling and the probe's arming ticks
MAX_STRESS_TICKS = 9_600
FIRE_LIFETIME = 12_000
UNLIMITED_ITEM_AGE = -32_768


def has_bridge(scenario: str) -> bool:
    return scenario in ("bridge", "bridge-drops", "combined")


def wanted_counts(scenario: str) -> dict[str, int]:
    expected = wanted_extra_counts(scenario)
    if scenario in ("fire", "combined"):
        expected["fire_animals"] = FIRE_ROWS * FIRE_COLUMNS
        expected["burning_animals"] = expected["fire_animals"]
    if scenario in ("flock", "combined"):
        expected["flock_chickens"] = FLOCK_ROWS * FLOCK_COLUMNS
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


def fill(
    x1: int,
    y1: int,
    z1: int,
    x2: int,
    y2: int,
    z2: int,
    block: str,
    mode: str = "",
) -> str:
    return f"fill {x1} {y1} {z1} {x2} {y2} {z2} minecraft:{block}{mode}"


def pen(x1: int, x2: int, z1: int, z2: int) -> list[str]:
    # A roof keeps rain from extinguishing the fire group during an A/B run
    return [
        fill(x1, PEN_FLOOR, z1, x2, PEN_FLOOR, z2, "stone"),
        fill(x1, PEN_FLOOR + 1, z1, x2, PEN_ROOF - 1, z2, "air"),
        fill(x1, PEN_FLOOR + 1, z1, x2, PEN_FLOOR + 1, z2, "oak_fence", " outline"),
        fill(x1, PEN_ROOF, z1, x2, PEN_ROOF, z2, "stone"),
    ]


def fire_animals() -> Iterable[str]:
    for row in range(FIRE_ROWS):
        for column in range(FIRE_COLUMNS):
            # Regeneration keeps ordinary fire damage active without exhausting the herd mid-run
            yield (
                f"summon minecraft:sheep {-46 + column}.5 {PEN_FLOOR + 1} {-46 + row}.5 "
                f'{{Tags:["tbs_fire"],Fire:{FIRE_LIFETIME}s,PersistenceRequired:1b,'
                f'active_effects:[{{id:"minecraft:regeneration",amplifier:2b,duration:{FIRE_LIFETIME},'
                "show_particles:0b,show_icon:0b}]}"
            )


def flock() -> Iterable[str]:
    for row in range(FLOCK_ROWS):
        for column in range(FLOCK_COLUMNS):
            yield (
                f"summon minecraft:chicken {23 + column}.5 {PEN_FLOOR + 1} {-46 + row}.5 "
                '{Tags:["tbs_flock"],PersistenceRequired:1b}'
            )


def item(x: int, y: int, z: int, tag: str, block: str = "netherrack") -> str:
    return (
        f"summon minecraft:item {x + 0.5} {y} {z + 0.5} "
        f'{{Tags:["{tag}"],Age:{UNLIMITED_ITEM_AGE}s,PickupDelay:{NO_PICKUP_OR_MERGE}s,'
        f'Item:{{id:"minecraft:{block}",count:1}}}}'
    )


def add_flow_channels(
    terrain: list[str],
    entities: list[str],
    counters: list[str],
    function: Callable[[str, Iterable[str]], None],
) -> None:
    y = ARENA_FLOOR + 1
    west_wall = ARENA_MIN - 1
    terrain.extend(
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
            terrain.extend(
                [
                    fill(x, y, z, x, y + 1, end, "air"),
                    f"setblock {x} {y} {z} minecraft:water",
                ]
            )
            entities.extend(
                item(x, y, z + index, "tbs_item", block)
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
    function(
        "flow/start",
        [
            "scoreboard objectives add tbs_flow dummy",
            "scoreboard players set #recycled tbs_flow 0",
            "execute store result score #start tbs_flow run time query gametime",
            f"schedule function takt_stress:flow/tick {FLOW_POLL_TICKS}t",
        ],
    )
    function(
        "flow/tick",
        [*recycle, f"schedule function takt_stress:flow/tick {FLOW_POLL_TICKS}t"],
    )
    function(
        "flow/count_unit",
        [
            "execute store result score #stack tbs_flow run data get entity @s Item.count",
            "scoreboard players operation #units tbs_flow += #stack tbs_flow",
        ],
    )
    counters.extend(
        [
            count(
                "moving_items",
                "@e[type=minecraft:item,tag=tbs_item,predicate=takt_stress:moving]",
            ),
            "scoreboard players set #units tbs_flow 0",
            "execute as @e[type=minecraft:item,tag=tbs_item] run function takt_stress:flow/count_unit",
            "execute store result storage takt_stress:work counts.item_units int 1 run scoreboard players get #units tbs_flow",
            "execute store result storage takt_stress:work counts.flow_recycled int 1 run scoreboard players get #recycled tbs_flow",
            "execute store result score #elapsed tbs_flow run time query gametime",
            "scoreboard players operation #elapsed tbs_flow -= #start tbs_flow",
            "execute store result storage takt_stress:work counts.flow_elapsed int 1 run scoreboard players get #elapsed tbs_flow",
        ]
    )


def bridge() -> list[str]:
    return [
        fill(-10, BRIDGE_FLOOR + 1, 12, 10, BRIDGE_FLOOR + 3, 20, "air"),
        fill(-10, BRIDGE_FLOOR, 12, -3, BRIDGE_FLOOR, 20, "stone"),
        fill(3, BRIDGE_FLOOR, 12, 10, BRIDGE_FLOOR, 20, "stone"),
        fill(-2, BRIDGE_FLOOR, BRIDGE_Z, 2, BRIDGE_FLOOR, BRIDGE_Z, "stone"),
    ]


def bridge_cows() -> Iterable[str]:
    for index in range(BRIDGE_HERD):
        # All starting cells are within the vanilla wheat temptation range of the eastern bait
        x = -3.9 + (index % 4) * 0.2
        z = BRIDGE_Z - 1 + index // 4
        yield (
            f"summon minecraft:cow {x:.1f} {BRIDGE_FLOOR + 1} {z + 0.5} "
            '{Tags:["tbs_cow","tbs_west"],PersistenceRequired:1b}'
        )


def count(key: str, selector: str) -> str:
    return f"execute store result storage takt_stress:work counts.{key} int 1 if entity {selector}"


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
    function("load", [f"forceload add {low} {low} {high} {high}"])
    corners = " ".join(
        f"if loaded {x} {ARENA_FLOOR} {z}" for x in (low, high) for z in (low, high)
    )
    function("loaded", [f"execute {corners} run say TAKT_STRESS_LOADED"])

    expected = wanted_counts(scenario)
    terrain: list[str] = []
    entities: list[str] = []
    counters = ["data modify storage takt_stress:work counts set value {}"]
    if "fire_animals" in expected:
        terrain.extend(pen(-48, -22, -48, -28))
        entities.extend(fire_animals())
        counters.extend(
            [
                count("fire_animals", "@e[tag=tbs_fire]"),
                count(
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
        terrain.extend(pen(20, 47, -48, -24))
        entities.extend(flock())
        counters.append(count("flock_chickens", "@e[tag=tbs_flock]"))
    if "dropped_items" in expected:
        counters.append(count("dropped_items", "@e[type=minecraft:item,tag=tbs_item]"))
        if moving:
            add_flow_channels(terrain, entities, counters, function)
            movement = {
                "type": "minecraft:entity_properties",
                "entity": "this",
                "predicate": {"movement": {"speed": {"min": MOVING_SPEED}}},
            }
            datapack.predicate("moving", movement)
        else:
            terrain.append(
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
            entities.extend(
                item(x, ARENA_FLOOR + 1, z, "tbs_item")
                for x in positions
                for z in positions
            )
    if has_bridge(scenario):
        terrain.extend(bridge())
        entities.extend(bridge_cows())
        if scenario in ("bridge-drops", "combined"):
            entities.extend(
                item(x, BRIDGE_FLOOR + 1, BRIDGE_Z, "tbs_bridge_item")
                for x in BRIDGE_SITE_ITEMS
            )
            counters.append(
                count("bridge_items", "@e[type=minecraft:item,tag=tbs_bridge_item]")
            )
        counters.extend(
            [
                count("bridge_cows", "@e[tag=tbs_cow]"),
                count("bridge_crossed_cows", "@e[tag=tbs_cow,tag=tbs_crossed]"),
                "execute store result storage takt_stress:work counts.bridge_crossings int 1 "
                "run scoreboard players get #arrivals tbs_bridge",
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
                    f"tp {BRIDGE_PLAYER} {x} {BRIDGE_FLOOR + 1} {BRIDGE_Z + 0.5}",
                    f"schedule function takt_stress:bridge/{other} {BRIDGE_SWITCH_TICKS}t",
                ],
            )
        function(
            "bridge/player",
            [
                f"player {BRIDGE_PLAYER} spawn at 4.5 {BRIDGE_FLOOR + 1} {BRIDGE_Z + 0.5} "
                "facing 0 0 in minecraft:overworld in survival",
            ],
        )
        function(
            "bridge/start",
            [
                f"item replace entity {BRIDGE_PLAYER} weapon.mainhand with minecraft:wheat",
                "scoreboard objectives add tbs_bridge dummy",
                "scoreboard players set #arrivals tbs_bridge 0",
                "function takt_stress:bridge/east",
                "function takt_stress:bridge/tick",
                "say TAKT_STRESS_BRIDGE_STARTED",
            ],
        )
    append_extra_scenario(scenario, ARENA_FLOOR, terrain, entities, counters, function)
    function("build", [*terrain, "say TAKT_STRESS_BUILT"])
    function("spawn", [*entities, "say TAKT_STRESS_SPAWNED"])
    function("counts", counters)
