"""Select the fixture mods shared by every variant in a comparison"""

from collections.abc import Mapping
from dataclasses import dataclass, replace
from pathlib import Path
from typing import Literal

from tools.server.mods import check_jar_names

ROLE_MODS = frozenset({"takt", "takt_test", "takt_benchmark_probe"})


@dataclass(frozen=True, slots=True)
class ModSelection:
    base: Literal["minimal", "pack"]
    include: frozenset[str] = frozenset()
    exclude: frozenset[str] = frozenset()

    def __post_init__(self) -> None:
        if reserved := (self.include | self.exclude) & ROLE_MODS:
            raise ValueError(
                f"Select Takt and probes separately: {', '.join(sorted(reserved))}"
            )
        if conflicts := self.include & self.exclude:
            raise ValueError(
                f"Mods both included and excluded: {', '.join(sorted(conflicts))}"
            )

    @classmethod
    def minimal(cls, *ids: str) -> "ModSelection":
        return cls("minimal", frozenset(ids))

    @classmethod
    def pack(cls) -> "ModSelection":
        return cls("pack")

    def with_mods(self, *ids: str) -> "ModSelection":
        return replace(self, include=self.include.union(ids))

    def without(self, *ids: str) -> "ModSelection":
        return replace(self, exclude=self.exclude.union(ids))

    def resolve(self, inventory: Mapping[str, Path]) -> dict[str, Path]:
        if missing := self.include - inventory.keys():
            raise ValueError(f"Missing fixture mods: {', '.join(sorted(missing))}")
        selected = self.include
        if self.base == "pack":
            selected = frozenset(inventory) - ROLE_MODS - self.exclude
        jars = {mod: inventory[mod] for mod in sorted(selected)}
        check_jar_names(jars)
        return jars


@dataclass(frozen=True, slots=True)
class Environment:
    name: str
    mods: ModSelection

    def matrix(self) -> tuple["Environment", ...]:
        """Only the two integrations vary, even when the pack contains both"""
        integrations = frozenset({"lithium", "vmp"})
        base = ModSelection(
            self.mods.base,
            self.mods.include - integrations,
            self.mods.exclude - integrations,
        )
        return (
            Environment("neither", base.without("lithium", "vmp")),
            Environment("lithium", base.with_mods("lithium").without("vmp")),
            Environment("vmp", base.with_mods("vmp").without("lithium")),
            Environment("lithium-vmp", base.with_mods("lithium", "vmp")),
        )
