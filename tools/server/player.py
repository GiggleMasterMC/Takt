"""Carpet player commands bound to the session that created the player"""

from dataclasses import dataclass

from .console import Console


@dataclass(frozen=True, slots=True)
class Player:
    name: str
    console: Console

    def spawn(self) -> None:
        self.console.query(f"player {self.name} spawn", f"{self.name} joined the game")

    def logout(self) -> None:
        self.console.query(f"player {self.name} kill", f"{self.name} left the game")

    def set_level(self, level: int) -> None:
        self.console.query(
            f"experience set {self.name} {level} levels",
            f"Set {level} experience levels",
        )

    def assert_loaded(self, level: int) -> None:
        line = self.console.query(
            f"experience query {self.name} levels", "experience level"
        ).string
        assert f" {level} " in line, line
