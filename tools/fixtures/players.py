"""Carpet spawn positions and equipment for generated Overworld workloads"""

from dataclasses import dataclass
from typing import Literal

from tools.server import Console


@dataclass(frozen=True, slots=True)
class CarpetPlayer:
    name: str
    x: int
    y: int
    z: int
    pitch: int = 0
    mode: Literal["survival", "creative"] = "survival"

    def spawn(self) -> str:
        return (
            f"player {self.name} spawn at {self.x + 0.5} {self.y} {self.z + 0.5} "
            f"facing 0 {self.pitch} in minecraft:overworld in {self.mode}"
        )

    def equip(self, item: str) -> str:
        return f"item replace entity {self.name} weapon.mainhand with minecraft:{item}"


def check_players(console: Console, players: tuple[CarpetPlayer, ...]) -> None:
    console.expect(rf"\b{players[-1].name} joined the game", 60)
    reply = console.query("list", r"There are \d+ of a max of \d+ players online: (.*)")
    online = {name.strip() for name in reply[1].split(",")}
    for player in players:
        if player.name not in online:
            raise AssertionError(
                f"Carpet bot {player.name} is missing, see {console.log}"
            )
