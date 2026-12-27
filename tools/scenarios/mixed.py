"""Build the repeatable Carpet workload in an isolated Minecraft 26.3 world"""

# pyright: strict

from tools.server import Console
from tools.benchmark.metrics import Metric, Role, Source
from tools.benchmark.scenario import Prepared, Snapshot, TickMode

from tools.fixtures.datapack import Datapack, wait_for_sites
from tools.fixtures.entities import grazing_animals
from tools.fixtures.players import CarpetPlayer, check_players
from tools.fixtures.structures import Region


FLOOR = 210
Y = FLOOR + 1
Z = 8
WALKERS = (CarpetPlayer("TaktWalkA", 8, Y, Z), CarpetPlayer("TaktWalkB", 328, Y, Z))
FIGHTER = CarpetPlayer("TaktFight", 648, Y, Z)
FARMER = CarpetPlayer("TaktFarm", 656, Y, Z, pitch=26)
BUILDER = CarpetPlayer("TaktBuild", 968, Y, Z, mode="creative")
PLAYERS = (*WALKERS, FIGHTER, FARMER, BUILDER)

# The fighter and farmer share a platform
SITES = (*(walker.x for walker in WALKERS), FIGHTER.x, BUILDER.x)
PREPARE_RADIUS = 80
STATS: dict[tuple[str, str], str] = {
    **{(walker.name, "tb_waypoints"): "waypoints" for walker in WALKERS},
    (FIGHTER.name, "tb_kills"): "husks_killed",
    (FARMER.name, "tb_harvests"): "wheat_harvested",
    (BUILDER.name, "tb_places"): "blocks_placed",
}


class Mixed(Prepared):
    description = "Five Carpet players walking, fighting, farming and building"
    mode = TickMode.FLEXIBLE
    requires = ("carpet",)
    namespace = "takt_bench"
    storage = "workload"
    pack_description = "Takt Carpet benchmark"
    metrics = tuple(
        Metric(f"{name}_{label}", "actions", Role.WORK, Source.DELTA)
        for (name, _), label in STATS.items()
    )

    def build(self, pack: Datapack) -> None:
        build_sites(pack)

    def prepare(self, console: Console) -> None:
        console.send(
            "execute in minecraft:overworld run function takt_bench:load_sites"
        )
        # A forced region ticket starts generation. Wait for the outer chunk corners before building
        wait_for_sites(console, "takt_bench", "TAKT_SITES_LOADED")
        console.query(
            "execute in minecraft:overworld run function takt_bench:build",
            r"TAKT_SITES_BUILT",
        )
        console.send("function takt_bench:objectives")

    def start(self, console: Console) -> None:
        console.send("execute in minecraft:overworld run function takt_bench:spawn")
        check_players(console, PLAYERS)
        console.send("execute in minecraft:overworld run function takt_bench:start")

    def validate(self, sample: Snapshot) -> None:
        if sample.explosions:
            raise ValueError("Unexpected explosions during mixed workload")

    def validate_run(
        self, initial: Snapshot, before: Snapshot, after: Snapshot, sprint: bool
    ) -> None:
        for name, value in after.counts.items():
            if value <= before.counts[name]:
                raise ValueError(f"Workload action stalled: {name}")


def build_sites(pack: Datapack) -> None:
    function = pack.function

    sites = [
        Region(
            x - PREPARE_RADIUS,
            Z - PREPARE_RADIUS,
            x + PREPARE_RADIUS,
            Z + PREPARE_RADIUS,
        )
        for x in SITES
    ]
    function("load_sites", (site.force_load() for site in sites))
    corners = " ".join(site.loaded(Y) for site in sites)
    function("loaded", [f"execute {corners} run say TAKT_SITES_LOADED"])

    platforms: list[str] = []
    for x in SITES:
        platforms.extend(Region(x - 16, -4, x + 16, 31).platform(FLOOR))
    # Pens retain a modest group of real ticking mobs even when natural spawning is sparse
    for walker in WALKERS:
        platforms.append(
            f"fill {walker.x + 4} {Y} 1 {walker.x + 13} {Y} 24 minecraft:oak_fence outline"
        )
        platforms.extend(grazing_animals(walker.x + 7, Y))
    platforms.extend(
        [
            f"setblock {FARMER.x} {FLOOR} 11 minecraft:farmland[moisture=7]",
            f"setblock {FARMER.x} {Y} 11 minecraft:wheat[age=7]",
            f"setblock {FARMER.x + 1} {FLOOR} 11 minecraft:water",
            f"setblock {BUILDER.x} {Y + 1} 11 minecraft:stone",
            "say TAKT_SITES_BUILT",
        ]
    )
    function("build", platforms)

    function("spawn", (player.spawn() for player in PLAYERS))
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
            *[f"player {walker.name} move forward" for walker in WALKERS],
            FIGHTER.equip("iron_sword"),
            BUILDER.equip("cobblestone 64"),
            f"player {FIGHTER.name} attack interval 10",
            f"player {FARMER.name} attack interval 10",
            f"player {BUILDER.name} use interval 10",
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
            f'execute unless entity @e[type=minecraft:husk,tag=tb_fight] run summon minecraft:husk {FIGHTER.x}.5 {Y} 10.1 {{Health:1f,NoAI:1b,Tags:["tb_fight"]}}',
            "schedule function takt_bench:mobs 40t",
        ],
    )
    waypoints: list[str] = []
    for walker in WALKERS:
        name = walker.name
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
            f"execute if block {FARMER.x} {Y} 11 minecraft:air run setblock {FARMER.x} {Y} 11 minecraft:wheat[age=7]",
            f"execute if block {BUILDER.x} {Y + 1} 10 minecraft:cobblestone run setblock {BUILDER.x} {Y + 1} 10 minecraft:air",
            "schedule function takt_bench:cycle 10t",
        ],
    )
