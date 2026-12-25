"""Build the repeatable Carpet workload in an isolated Minecraft 26.3 world"""

# pyright: strict

from pathlib import Path

from benchmark_pack import Datapack


FLOOR = 210
Y = FLOOR + 1
WALKERS: dict[str, int] = {"TaktWalkA": 8, "TaktWalkB": 328}
FIGHTER = "TaktFight"
FIGHT_X = 648
FARMER = "TaktFarm"
FARM_X = 656
BUILDER = "TaktBuild"
BUILD_X = 968

# Each site is centered within a chunk so the forced preparation area covers its view distance
SITES = (*WALKERS.values(), FIGHT_X, BUILD_X)
Z = 8
PREPARE_RADIUS = 80
STATS: dict[tuple[str, str], str] = {
    **{(name, "tb_waypoints"): "waypoints" for name in WALKERS},
    (FIGHTER, "tb_kills"): "husks_killed",
    (FARMER, "tb_harvests"): "wheat_harvested",
    (BUILDER, "tb_places"): "blocks_placed",
}


def create_pack(world: Path) -> None:
    pack = Datapack(
        world / "datapacks/takt_bench", "takt_bench", "Takt Carpet benchmark"
    )
    function = pack.function

    function(
        "load_sites",
        [
            f"forceload add {x - PREPARE_RADIUS} {Z - PREPARE_RADIUS} {x + PREPARE_RADIUS} {Z + PREPARE_RADIUS}"
            for x in SITES
        ],
    )
    # Check every corner before filling platforms and saving the common world
    corners = " ".join(
        f"if loaded {x + dx} {Y} {Z + dz}"
        for x in SITES
        for dx in (-PREPARE_RADIUS, PREPARE_RADIUS)
        for dz in (-PREPARE_RADIUS, PREPARE_RADIUS)
    )
    function("loaded", [f"execute {corners} run say TAKT_SITES_LOADED"])

    platforms: list[str] = []
    for x in SITES:
        platforms.append(
            f"fill {x - 16} {FLOOR} -4 {x + 16} {FLOOR} 31 minecraft:stone"
        )
        platforms.append(f"fill {x - 16} {Y} -4 {x + 16} {Y + 3} 31 minecraft:air")
    # Pens retain a modest group of real ticking mobs even when natural spawning is sparse
    for x in WALKERS.values():
        platforms.extend(
            [
                f"fill {x + 4} {Y} 1 {x + 13} {Y} 24 minecraft:oak_fence outline",
                *[
                    f"summon {'minecraft:sheep' if index % 2 else 'minecraft:cow'} "
                    f"{x + 7 + index % 4} {Y} {3 + index // 4 * 3} {{PersistenceRequired:1b}}"
                    for index in range(24)
                ],
            ]
        )
    platforms.extend(
        [
            f"setblock {FARM_X} {FLOOR} 11 minecraft:farmland[moisture=7]",
            f"setblock {FARM_X} {Y} 11 minecraft:wheat[age=7]",
            f"setblock {FARM_X + 1} {FLOOR} 11 minecraft:water",
            f"setblock {BUILD_X} {Y + 1} 11 minecraft:stone",
            "say TAKT_SITES_BUILT",
        ]
    )
    function("build", platforms)

    function(
        "spawn",
        [
            *[
                f"player {name} spawn at {x}.5 {Y} 8.5 facing 0 0 in minecraft:overworld in survival"
                for name, x in WALKERS.items()
            ],
            f"player {FIGHTER} spawn at {FIGHT_X}.5 {Y} 8.5 facing 0 0 in minecraft:overworld in survival",
            f"player {FARMER} spawn at {FARM_X}.5 {Y} 8.5 facing 0 26 in minecraft:overworld in survival",
            f"player {BUILDER} spawn at {BUILD_X}.5 {Y} 8.5 facing 0 0 in minecraft:overworld in creative",
        ],
    )
    function(
        "objectives",
        [
            # Carpet moves bots directly, without awarding Vanilla's client-packet-based walking stat
            "scoreboard objectives add tb_waypoints dummy",
            "scoreboard objectives add tb_kills minecraft.killed:minecraft.husk",
            "scoreboard objectives add tb_harvests minecraft.mined:minecraft.wheat",
            "scoreboard objectives add tb_places minecraft.used:minecraft.cobblestone",
        ],
    )
    function(
        "start",
        [
            *[f"player {name} move forward" for name in WALKERS],
            f"item replace entity {FIGHTER} weapon.mainhand with minecraft:iron_sword",
            f"item replace entity {BUILDER} weapon.mainhand with minecraft:cobblestone 64",
            f"player {FIGHTER} attack interval 10",
            f"player {FARMER} attack interval 10",
            f"player {BUILDER} use interval 10",
            "function takt_bench:mobs",
            "function takt_bench:cycle",
        ],
    )
    function(
        "counts",
        [
            "data modify storage takt_bench:workload counts set value {}",
            *[
                f"execute store result storage takt_bench:workload counts.{name}_{key} int 1 "
                f"run scoreboard players get {name} {objective}"
                for (name, objective), key in STATS.items()
            ],
        ],
    )
    function(
        "mobs",
        [
            # A controlled target in sword reach keeps combat active. Normal mobs elsewhere still tick
            f'execute unless entity @e[type=minecraft:husk,tag=tb_fight] run summon minecraft:husk {FIGHT_X}.5 {Y} 10.1 {{Health:1f,NoAI:1b,Tags:["tb_fight"]}}',
            "schedule function takt_bench:mobs 40t",
        ],
    )
    waypoints: list[str] = []
    for name in WALKERS:
        # Count each turn once, when a bot actually arrives at an end of its lane
        set_north = f"walk/{name.lower()}_north"
        set_south = f"walk/{name.lower()}_south"
        function(
            set_north,
            [
                f"player {name} look north",
                "tag @s add tb_north",
                "scoreboard players add @s tb_waypoints 1",
            ],
        )
        function(
            set_south,
            [
                f"player {name} look south",
                "tag @s remove tb_north",
                "scoreboard players add @s tb_waypoints 1",
            ],
        )
        waypoints.extend(
            [
                f"execute as {name} at @s if entity @s[tag=!tb_north,z=20,dz=9] run function takt_bench:{set_north}",
                f"execute as {name} at @s if entity @s[tag=tb_north,z=-2,dz=4] run function takt_bench:{set_south}",
            ]
        )
    function(
        "cycle",
        [
            *waypoints,
            f"execute if block {FARM_X} {Y} 11 minecraft:air run setblock {FARM_X} {Y} 11 minecraft:wheat[age=7]",
            f"execute if block {BUILD_X} {Y + 1} 10 minecraft:cobblestone run setblock {BUILD_X} {Y + 1} 10 minecraft:air",
            "schedule function takt_bench:cycle 10t",
        ],
    )
