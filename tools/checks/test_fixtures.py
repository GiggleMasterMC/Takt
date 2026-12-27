"""Check the commands Minecraft receives from the benchmark fixtures"""

from collections.abc import Iterator
from pathlib import Path
from tempfile import TemporaryDirectory

import pytest

from tools.benchmark.scenarios import stress, workload
from tools.server.config import LOCAL


@pytest.fixture
def root() -> Iterator[Path]:
    LOCAL.mkdir(exist_ok=True)
    with TemporaryDirectory(dir=LOCAL) as directory:
        yield Path(directory)


def commands(functions: Path, name: str) -> list[str]:
    return (functions / f"{name}.mcfunction").read_text(encoding="utf-8").splitlines()


def arena(root: Path, name: str) -> Path:
    stress.create_stress_pack(root / name, name)
    return root / name / "data/takt_stress/function"


def mixed(root: Path) -> Path:
    workload.create_pack(root)
    return root / "datapacks/takt_bench/data/takt_bench/function"


def test_force_load_checks_each_site_in_order(root: Path) -> None:
    functions = mixed(root)
    centers = (8, 328, 648, 968)
    assert commands(functions, "load_sites") == [
        f"forceload add {x - 80} -72 {x + 80} 88" for x in centers
    ]
    corners = " ".join(
        f"if loaded {x + dx} 211 {z}"
        for x in centers
        for dx in (-80, 80)
        for z in (-72, 88)
    )
    assert commands(functions, "loaded") == [
        f"execute {corners} run say TAKT_SITES_LOADED"
    ]


def test_water_channels_include_the_outer_glass_wall(root: Path) -> None:
    flow = arena(root, "moving-drops")
    assert commands(flow, "load") == ["forceload add -49 -49 48 48"]
    assert commands(flow, "build")[0] == "fill -49 273 -49 48 274 48 minecraft:glass"
    assert commands(flow, "spawn")[-1] == "say TAKT_STRESS_SPAWNED"
    assert (
        commands(flow, "counts")[0]
        == "data modify storage takt_stress:work counts set value {}"
    )


def test_combined_pens_precede_the_bridge(root: Path) -> None:
    build = commands(arena(root, "combined"), "build")
    assert build[:4] == [
        "fill -48 276 -48 -22 276 -28 minecraft:stone",
        "fill -48 277 -48 -22 280 -28 minecraft:air",
        "fill -48 277 -48 -22 277 -28 minecraft:oak_fence outline",
        "fill -48 281 -48 -22 281 -28 minecraft:stone",
    ]
    assert build[7] == "fill 20 281 -48 47 281 -24 minecraft:stone"
    assert build[-2:] == [
        "fill -2 276 16 2 276 16 minecraft:stone",
        "say TAKT_STRESS_BUILT",
    ]
