"""Run piston pushes and dropped blocks before two isolated Nether blasts"""

# pyright: strict

from __future__ import annotations

from typing import TYPE_CHECKING
from collections.abc import Iterator
from pathlib import Path
import shutil

from tools.fixtures.datapack import Datapack

if TYPE_CHECKING:
    from tools.server import Console


WAVE_TICKS = 20
WAVE_SIZE = 12
BURST_SIZE = 10_000
BURSTS = ("first", "repeat")
NETHER = "execute in minecraft:the_nether run "


def burst() -> Iterator[str]:
    yield "fill 632 208 -8 662 213 23 air"
    yield "fill 640 214 0 655 223 15 air"
    yield "fill 632 207 -8 662 207 23 obsidian"
    yield "fill 646 208 10 646 210 10 glass"
    yield "setblock 652 208 9 glass"
    for i in range(3):
        yield (
            f"summon iron_golem {649 + i} 208 12 "
            f'{{UUID:[I;61,42,3,{i + 1}],NoAI:1b,Tags:["tb_victim"]}}'
        )
    for i in range(BURST_SIZE):
        x = 648.1 + (i % 7) * 0.13
        z = 8.1 + (i // 7 % 7) * 0.13
        yield (
            f"summon tnt {x:.2f} 208.5 {z:.2f} "
            f'{{UUID:[I;24,44,66,{i + 1}],fuse:1s,Motion:[0.0d,0.0d,0.0d],Tags:["tb_tnt"]}}'
        )
    yield "say TAKT_BURST_READY"


def create_tnt_pack(pack: Datapack) -> None:
    pack.function("load", [NETHER + "forceload add 624 -16 672 32"])
    corners = " ".join(f"if loaded {x} 208 {z}" for x in (624, 672) for z in (-16, 32))
    pack.function(
        "loaded",
        [f"execute in minecraft:the_nether {corners} run say TAKT_STRESS_LOADED"],
    )
    pack.function(
        "build",
        [
            "gamerule spawn_mobs false",
            "gamerule block_drops true",
            NETHER + "fill 641 207 1 662 207 15 obsidian",
            NETHER + "fill 641 208 1 662 215 15 air",
            "scoreboard objectives add tbs_tnt dummy",
            "scoreboard players set #pushed tbs_tnt 0",
            "scoreboard players set #waves tbs_tnt 0",
            "say TAKT_STRESS_BUILT",
        ],
    )
    pack.function(
        "spawn", ["schedule function takt_stress:wave 4t", "say TAKT_STRESS_SPAWNED"]
    )
    pack.function(
        "wave",
        [
            NETHER + "fill 646 208 6 652 211 10 air",
            NETHER + "fill 650 208 7 651 210 9 netherrack",
            NETHER + "setblock 647 208 8 piston[facing=east]",
            *[
                NETHER
                + 'summon tnt 648.49 208 8.5 {fuse:8s,Motion:[0.0d,0.0d,0.0d],Tags:["tb_tnt"]}'
                for _ in range(WAVE_SIZE)
            ],
            NETHER + "setblock 646 208 8 redstone_block",
            # Keep one blast outside the stack so later blasts cannot destroy all the drops
            NETHER + "fill 658 208 7 660 210 9 netherrack",
            NETHER
            + 'summon tnt 657.5 208 8.5 {fuse:8s,Motion:[0.0d,0.0d,0.0d],Tags:["tb_tnt"]}',
            "schedule function takt_stress:pushed 4t",
            "schedule function takt_stress:drops 10t",
            f"schedule function takt_stress:wave {WAVE_TICKS}t",
        ],
    )
    pack.function(
        "pushed",
        [
            "execute in minecraft:the_nether if block 647 208 8 piston[extended=true] "
            "as @e[tag=tb_tnt,x=649,y=208,z=8,dx=1,dy=2,dz=0] run scoreboard players add #pushed tbs_tnt 1"
        ],
    )
    pack.function(
        "drops",
        [
            "execute in minecraft:the_nether if block 658 208 8 air "
            "if entity @e[type=item,x=657,y=208,z=8,distance=..6] run scoreboard players add #waves tbs_tnt 1",
            NETHER + "kill @e[type=item,x=652,y=208,z=8,distance=..16]",
        ],
    )
    pack.function(
        "counts",
        [
            f"execute store result storage takt_stress:work counts.{key} int 1 "
            f"run scoreboard players get #{key} tbs_tnt"
            for key in ("pushed", "waves")
        ],
    )
    pack.function("burst", burst())


def validate_interval(warmup: int, ticks: int, sprint: bool) -> None:
    if not sprint or warmup % WAVE_TICKS or ticks % WAVE_TICKS:
        raise ValueError(
            f"TNT needs --sprint and whole {WAVE_TICKS}-tick waves in both intervals"
        )


def validate_waves(counts: dict[str, int], ticks: int, explosions: int) -> None:
    waves = ticks // WAVE_TICKS
    expected = waves * WAVE_SIZE
    if counts != {"waves": waves, "pushed": expected} or explosions != expected + waves:
        raise ValueError(
            f"Expected {waves} waves of {WAVE_SIZE + 1} TNT, got {counts} and {explosions} blasts"
        )


def validate_burst(label: str, explosions: int) -> None:
    if explosions != BURST_SIZE:
        raise ValueError(f"{label} burst ended after {explosions} explosions")


def arm_burst(console: Console) -> None:
    console.query(NETHER + "function takt_stress:burst", "TAKT_BURST_READY", 120)
    count = console.query(NETHER + "execute if entity @e[tag=tb_tnt]", r"Count: (\d+)")
    if int(count[1]) != BURST_SIZE:
        raise ValueError(f"Expected {BURST_SIZE} TNT, got {count[1]}")


def copy_sample(directory: Path, source: str, target: str) -> None:
    for name in ("ticks.csv", "metrics.json"):
        shutil.copy2(directory / f"{source}-{name}", directory / f"{target}-{name}")


def interrupted_bursts(path: Path, measured_ticks: int) -> set[str]:
    """The wave report stays usable when a later burst exhausts the command chain"""
    interrupted: set[str] = set()
    waves_complete = False
    burst = iter(BURSTS)
    current = "burst setup"
    with path.open(encoding="utf-8", errors="replace") as log:
        for line in log:
            if f"TAKT_BENCH_DONE ticks={measured_ticks} " in line:
                waves_complete = True
            elif "TAKT_BURST_READY" in line:
                current = next(burst, "extra burst")
            elif "Command execution stopped due to limit" in line:
                if not waves_complete:
                    raise ValueError(
                        f"Command limit reached before waves finished: {path}"
                    )
                interrupted.add(current)
    return interrupted
