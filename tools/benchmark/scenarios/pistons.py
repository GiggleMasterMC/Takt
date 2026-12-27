"""Move one distinct block per sticky piston, then verify both ends of each stroke"""

from collections.abc import Iterator

from .pack import Datapack
from .storage import store_count


COLORS = (
    "white",
    "orange",
    "magenta",
    "light_blue",
    "yellow",
    "lime",
    "pink",
    "gray",
    "light_gray",
    "cyan",
    "purple",
    "blue",
    "brown",
    "green",
    "red",
    "black",
)
LANES = len(COLORS)
CYCLE_TICKS = 20
SETTLE_TICKS = 6
OBJECTIVE = "tbs_pistons"


def check_positions(y: int, *, extended: bool) -> Iterator[str]:
    # Match each color at its assigned coordinate so a permutation cannot pass
    for z, color in enumerate(COLORS):
        block = f"minecraft:{color}_concrete"
        near = "minecraft:piston_head[facing=east,type=sticky]" if extended else block
        far = block if extended else "minecraft:air"
        state = "extended=true" if extended else "extended=false"
        yield (
            f"execute if block 3 {y} {z} minecraft:sticky_piston[facing=east,{state}] "
            f"if block 4 {y} {z} {near} if block 5 {y} {z} {far} "
            f"run scoreboard players add #matched {OBJECTIVE} 1"
        )


def create_piston_pack(pack: Datapack, y: int) -> None:
    function = pack.function
    function("load", ["forceload add 0 0"])
    function("loaded", [f"execute if loaded 0 {y} 0 run say TAKT_STRESS_LOADED"])
    function(
        "build",
        [
            f"fill 2 {y} 0 5 {y} {LANES - 1} minecraft:air",
            f"fill 3 {y} 0 3 {y} {LANES - 1} minecraft:sticky_piston[facing=east]",
            *(
                f"setblock 4 {y} {z} minecraft:{color}_concrete"
                for z, color in enumerate(COLORS)
            ),
            f"scoreboard objectives add {OBJECTIVE} dummy",
            f"scoreboard players set #pushes {OBJECTIVE} 0",
            f"scoreboard players set #returns {OBJECTIVE} 0",
            "say TAKT_STRESS_BUILT",
        ],
    )
    # The first four ticks leave both sprint transition ticks outside the strokes
    function(
        "spawn",
        ["schedule function takt_stress:push 4t", "say TAKT_STRESS_SPAWNED"],
    )
    power = f"fill 2 {y} 0 2 {y} {LANES - 1}"
    function(
        "push",
        [
            f"{power} minecraft:redstone_block",
            f"schedule function takt_stress:pull {SETTLE_TICKS}t",
            f"schedule function takt_stress:push {CYCLE_TICKS}t",
        ],
    )
    function(
        "pull",
        [
            f"scoreboard players set #matched {OBJECTIVE} 0",
            *check_positions(y, extended=True),
            f"scoreboard players operation #pushes {OBJECTIVE} += #matched {OBJECTIVE}",
            f"{power} minecraft:air",
            f"schedule function takt_stress:returned {SETTLE_TICKS}t",
        ],
    )
    function(
        "home",
        [
            f"scoreboard players set #matched {OBJECTIVE} 0",
            *check_positions(y, extended=False),
        ],
    )
    function(
        "returned",
        [
            "function takt_stress:home",
            f"scoreboard players operation #returns {OBJECTIVE} += #matched {OBJECTIVE}",
        ],
    )
    function(
        "counts",
        [
            "data modify storage takt_stress:work counts set value {}",
            "function takt_stress:home",
            store_count("piston_home", "matched", OBJECTIVE),
            store_count("piston_pushes", "pushes", OBJECTIVE),
            store_count("piston_returns", "returns", OBJECTIVE),
        ],
    )


def validate_interval(warmup: int, ticks: int, sprint: bool) -> None:
    if not sprint or any(n <= 0 or n % CYCLE_TICKS for n in (warmup, ticks)):
        raise ValueError(f"Pistons need --sprint and whole {CYCLE_TICKS}-tick cycles")


def validate_positions(counts: dict[str, int], elapsed: int) -> None:
    strokes = elapsed // CYCLE_TICKS * LANES
    expected = {
        "piston_home": LANES,
        "piston_pushes": strokes,
        "piston_returns": strokes,
    }
    if counts != expected:
        raise ValueError(
            f"Pistons after {elapsed} ticks expected {expected}, got {counts}"
        )
