"""Move distinct loads with sticky pistons and verify both ends of every stroke"""

from collections.abc import Iterator
from dataclasses import dataclass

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


@dataclass(frozen=True, slots=True)
class PistonLayout:
    sticky_blocks: int = 0
    jvm: tuple[str, ...] = ()

    def cargo(self, z: int) -> tuple[str, ...]:
        # Slime and honey stay independent even when adjacent pistons move one tick apart
        sticky = "minecraft:honey_block" if z % 2 else "minecraft:slime_block"
        return (sticky,) * self.sticky_blocks + (f"minecraft:{COLORS[z]}_concrete",)


SCENARIOS = {
    "pistons": PistonLayout(),
    "piston-farm": PistonLayout(sticky_blocks=10, jvm=("-Dtaktbench.pistonFarm=true",)),
}


def check_positions(y: int, layout: PistonLayout, *, extended: bool) -> Iterator[str]:
    state = "extended=true" if extended else "extended=false"
    head = "minecraft:piston_head[facing=east,type=sticky]"
    for z in range(LANES):
        load = layout.cargo(z)
        expected = (head, *load) if extended else (*load, "minecraft:air")
        checks = " ".join(
            f"if block {x} {y} {z} {block}" for x, block in enumerate(expected, 4)
        )
        yield (
            f"execute if block 3 {y} {z} minecraft:sticky_piston[facing=east,{state}] "
            f"{checks} run scoreboard players add #matched {OBJECTIVE} 1"
        )


def create_piston_pack(pack: Datapack, y: int, layout: PistonLayout) -> None:
    end = 4 + len(layout.cargo(0))
    function = pack.function
    function("load", ["forceload add 0 0"])
    function("loaded", [f"execute if loaded 0 {y} 0 run say TAKT_STRESS_LOADED"])
    function(
        "build",
        [
            f"fill 2 {y - 1} 0 {end} {y + 1} {LANES - 1} minecraft:air",
            f"fill 3 {y} 0 3 {y} {LANES - 1} minecraft:sticky_piston[facing=east]",
            *(
                f"setblock {x} {y} {z} {block}"
                for z in range(LANES)
                for x, block in enumerate(layout.cargo(z), 4)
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
            *check_positions(y, layout, extended=True),
            f"scoreboard players operation #pushes {OBJECTIVE} += #matched {OBJECTIVE}",
            f"{power} minecraft:air",
            f"schedule function takt_stress:returned {SETTLE_TICKS}t",
        ],
    )
    function(
        "home",
        [
            f"scoreboard players set #matched {OBJECTIVE} 0",
            *check_positions(y, layout, extended=False),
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
