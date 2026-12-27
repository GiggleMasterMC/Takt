"""Place and load the Overworld sites shared by benchmark fixtures"""

from dataclasses import dataclass


# The mixed benchmark pads are at Y=210. These arenas reuse the prepared chunks above them
ARENA_FLOOR = 272
PEN_FLOOR = ARENA_FLOOR + 4
PEN_ROOF = PEN_FLOOR + 5
BRIDGE_Z = 16
BRIDGE_FLOOR = PEN_FLOOR


@dataclass(frozen=True, slots=True)
class Region:
    x1: int
    z1: int
    x2: int
    z2: int

    def force_load(self) -> str:
        return f"forceload add {self.x1} {self.z1} {self.x2} {self.z2}"

    def loaded(self, y: int) -> str:
        return " ".join(
            f"if loaded {x} {y} {z}"
            for x in (self.x1, self.x2)
            for z in (self.z1, self.z2)
        )

    def platform(self, floor: int) -> list[str]:
        return [
            fill(self.x1, floor, self.z1, self.x2, floor, self.z2, "stone"),
            fill(self.x1, floor + 1, self.z1, self.x2, floor + 4, self.z2, "air"),
        ]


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
        *Region(x1, z1, x2, z2).platform(PEN_FLOOR),
        fill(x1, PEN_FLOOR + 1, z1, x2, PEN_FLOOR + 1, z2, "oak_fence", " outline"),
        fill(x1, PEN_ROOF, z1, x2, PEN_ROOF, z2, "stone"),
    ]


def bridge() -> list[str]:
    return [
        fill(-10, BRIDGE_FLOOR + 1, 12, 10, BRIDGE_FLOOR + 3, 20, "air"),
        fill(-10, BRIDGE_FLOOR, 12, -3, BRIDGE_FLOOR, 20, "stone"),
        fill(3, BRIDGE_FLOOR, 12, 10, BRIDGE_FLOOR, 20, "stone"),
        fill(-2, BRIDGE_FLOOR, BRIDGE_Z, 2, BRIDGE_FLOOR, BRIDGE_Z, "stone"),
    ]
