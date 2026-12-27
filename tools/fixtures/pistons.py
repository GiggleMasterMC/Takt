"""Move distinct loads with sticky pistons and verify both ends of every stroke"""

from collections.abc import Iterator
from dataclasses import dataclass

from tools.benchmark.scenario import Snapshot
from tools.fixtures.datapack import Datapack, store_count
from tools.fixtures.structures import ARENA_FLOOR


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
    isolated: bool = False

    def __post_init__(self) -> None:
        # The extended tip at x = 5 + sticky_blocks must stay in the forced chunk
        if not 0 <= self.sticky_blocks <= 10:
            raise ValueError("A piston lane fits 0 to 10 sticky blocks")

    def cargo(self, z: int) -> tuple[str, ...]:
        # Slime and honey stay independent even when adjacent pistons move one tick apart
        sticky = "minecraft:honey_block" if z % 2 else "minecraft:slime_block"
        return (sticky,) * self.sticky_blocks + (f"minecraft:{COLORS[z]}_concrete",)

    def validate(self, sample: Snapshot) -> None:
        if sample.explosions:
            raise ValueError("Unexpected explosions during piston test")
        if sample.ticks % CYCLE_TICKS:
            raise ValueError(f"Pistons need whole {CYCLE_TICKS}-tick cycles")
        strokes = sample.ticks // CYCLE_TICKS * LANES
        expected = {
            "piston_home": LANES,
            "piston_pushes": strokes,
            "piston_returns": strokes,
        }
        if sample.counts != expected:
            raise ValueError(
                f"Pistons after {sample.ticks} ticks expected {expected}, got {sample.counts}"
            )

    def lanes(self) -> Iterator[tuple[int, int]]:
        y = ARENA_FLOOR + 1
        for lane in range(LANES):
            if self.isolated:
                yield y + 4 * (lane // 4), 1 + 4 * (lane % 4)
            else:
                yield y, lane

    def place(self, x: int, block: str) -> Iterator[str]:
        if self.isolated:
            for y, z in self.lanes():
                yield f"setblock {x} {y} {z} {block}"
        else:
            y = ARENA_FLOOR + 1
            yield f"fill {x} {y} 0 {x} {y} {LANES - 1} {block}"

    def build(self, pack: Datapack) -> None:
        y = ARENA_FLOOR + 1
        top = max(height for height, _ in self.lanes()) + 1
        end = 4 + len(self.cargo(0))
        function = pack.function
        function("load", ["forceload add 0 0"])
        function("loaded", [f"execute if loaded 0 {y} 0 run say TAKT_STRESS_LOADED"])
        function(
            "build",
            [
                f"fill 2 {y - 1} 0 {end} {top} {LANES - 1} minecraft:air",
                *self.place(3, "minecraft:sticky_piston[facing=east]"),
                *(
                    f"setblock {x} {height} {z} {block}"
                    for lane, (height, z) in enumerate(self.lanes())
                    for x, block in enumerate(self.cargo(lane), 4)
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
        function(
            "push",
            [
                *self.place(2, "minecraft:redstone_block"),
                f"schedule function takt_stress:pull {SETTLE_TICKS}t",
                f"schedule function takt_stress:push {CYCLE_TICKS}t",
            ],
        )
        function(
            "pull",
            [
                f"scoreboard players set #matched {OBJECTIVE} 0",
                *check_positions(self, extended=True),
                f"scoreboard players operation #pushes {OBJECTIVE} += #matched {OBJECTIVE}",
                *self.place(2, "minecraft:air"),
                f"schedule function takt_stress:returned {SETTLE_TICKS}t",
            ],
        )
        function(
            "home",
            [
                f"scoreboard players set #matched {OBJECTIVE} 0",
                *check_positions(self, extended=False),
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


def check_positions(layout: PistonLayout, *, extended: bool) -> Iterator[str]:
    state = "extended=true" if extended else "extended=false"
    head = "minecraft:piston_head[facing=east,type=sticky]"
    for lane, (y, z) in enumerate(layout.lanes()):
        load = layout.cargo(lane)
        expected = (head, *load) if extended else (*load, "minecraft:air")
        checks = " ".join(
            f"if block {x} {y} {z} {block}" for x, block in enumerate(expected, 4)
        )
        yield (
            f"execute if block 3 {y} {z} minecraft:sticky_piston[facing=east,{state}] "
            f"{checks} run scoreboard players add #matched {OBJECTIVE} 1"
        )
