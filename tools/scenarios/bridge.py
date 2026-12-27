from tools.benchmark.metrics import Metric, Role, Source
from tools.fixtures.datapack import StressSetup, count_entities, store_count
from tools.fixtures.entities import BRIDGE_HERD, bridge_cows, fixed_drop
from tools.fixtures.players import CarpetPlayer
from tools.fixtures.structures import BRIDGE_FLOOR, BRIDGE_Z, bridge
from tools.scenarios._arena import Arena
from tools.server import Console


BRIDGE_PLAYER = CarpetPlayer("TaktTempt", 4, BRIDGE_FLOOR + 1, BRIDGE_Z)
BRIDGE_SWITCH_TICKS = 140
BRIDGE_POLL_TICKS = 10


def count_arrival(side: str, previous_side: str, x: int, dx: int) -> str:
    return (
        f"execute as @e[tag=tbs_cow,tag={previous_side},x={x},y={BRIDGE_FLOOR + 1},z=12,dx={dx},dy=3,dz=8] "
        f"run function takt_stress:bridge/land_{side}"
    )


class Bridge(Arena):
    description = "Cows following wheat across a one-block-wide bridge"
    requires = ("carpet",)
    items = range(0)
    expected = {"bridge_cows": BRIDGE_HERD}
    metrics = (
        Metric("bridge_cows", "cows", Role.WORK, Source.SNAPSHOT),
        Metric("bridge_crossed_cows", "cows", Role.WORK, Source.SNAPSHOT),
        Metric("bridge_crossings", "crossings", Role.WORK, Source.DELTA),
    )

    def populate(self, setup: StressSetup) -> None:
        setup.terrain.extend(bridge())
        setup.spawn.extend(bridge_cows())
        if self.items:
            setup.spawn.extend(
                fixed_drop(x, BRIDGE_FLOOR + 1, BRIDGE_Z, "tbs_bridge_item")
                for x in self.items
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
        function = setup.pack.function
        # Count a crossing only when a cow arrives from the opposite side
        for side, action in (("east", "remove"), ("west", "add")):
            function(
                f"bridge/land_{side}",
                [
                    f"tag @s {action} tbs_west",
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

    def start(self, console: Console) -> None:
        console.query(
            "execute in minecraft:overworld run function takt_stress:bridge/player",
            rf"\b{BRIDGE_PLAYER.name} joined the game",
            60,
        )
        console.query(
            "execute in minecraft:overworld run function takt_stress:bridge/start",
            r"TAKT_STRESS_BRIDGE_STARTED",
        )
