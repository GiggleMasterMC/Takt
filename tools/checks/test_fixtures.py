"""Check the commands Minecraft receives from the benchmark fixtures"""

from collections.abc import Iterator
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import Mock

import pytest

from tools.benchmark.discovery import tick_scenario
from tools.scenarios import mixed as workload
from tools.scenarios.hopper_transfer import HopperTransfer
from tools.benchmark.scenario import Snapshot
from tools.fixtures.players import check_players
from tools.server.config import LOCAL


@pytest.fixture
def root() -> Iterator[Path]:
    LOCAL.mkdir(exist_ok=True)
    with TemporaryDirectory(dir=LOCAL) as directory:
        yield Path(directory)


def commands(functions: Path, name: str) -> list[str]:
    return (functions / f"{name}.mcfunction").read_text(encoding="utf-8").splitlines()


def arena(root: Path, name: str) -> Path:
    tick_scenario(name).write_pack(root / name)
    return root / name / "data/takt_stress/function"


def mixed(root: Path) -> Path:
    workload.Mixed().write_pack(root / "datapacks/takt_bench")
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


def test_mixed_players_keep_order_aim_and_mode(root: Path) -> None:
    functions = mixed(root)
    assert commands(functions, "spawn") == [
        f"player {name} spawn at {x} 211 8.5 facing 0 {pitch} in minecraft:overworld in {mode}"
        for name, x, pitch, mode in (
            ("TaktWalkA", 8.5, 0, "survival"),
            ("TaktWalkB", 328.5, 0, "survival"),
            ("TaktFight", 648.5, 0, "survival"),
            ("TaktFarm", 656.5, 26, "survival"),
            ("TaktBuild", 968.5, 0, "creative"),
        )
    ]
    assert commands(functions, "mobs")[-1] == "schedule function takt_bench:mobs 40t"
    assert commands(functions, "cycle")[-1] == "schedule function takt_bench:cycle 10t"


def test_player_names_must_match_in_full() -> None:
    console = Mock()
    names = [player.name for player in reversed(workload.PLAYERS)]
    console.query.return_value = ("", ", ".join(names))
    check_players(console, workload.PLAYERS)
    names[-1] += "2"
    console.query.return_value = ("", ", ".join(names))
    with pytest.raises(AssertionError, match="TaktWalkA is missing"):
        check_players(console, workload.PLAYERS)


def test_combined_preserves_spawn_order_and_bridge_timing(root: Path) -> None:
    functions = arena(root, "combined")
    spawn = commands(functions, "spawn")
    assert [line.split()[1] for line in spawn[:-1]] == (
        ["minecraft:sheep"] * 240
        + ["minecraft:chicken"] * 320
        + ["minecraft:item"] * 2304
        + ["minecraft:cow"] * 12
        + ["minecraft:item"] * 9
    )
    assert spawn[0].startswith("summon minecraft:sheep -46.5 277 -46.5 ")
    assert spawn[16].startswith("summon minecraft:sheep -46.5 277 -45.5 ")
    assert spawn[559].startswith("summon minecraft:chicken 38.5 277 -27.5 ")
    assert "Age:-32768s,PickupDelay:32767s" in spawn[560]
    assert commands(functions, "bridge/player") == [
        "player TaktTempt spawn at 4.5 277 16.5 facing 0 0 in minecraft:overworld in survival"
    ]
    assert (
        commands(functions, "bridge/east")[-1]
        == "schedule function takt_stress:bridge/west 140t"
    )
    assert (
        commands(functions, "bridge/tick")[-1]
        == "schedule function takt_stress:bridge/tick 10t"
    )


def test_flow_and_merging_count_units_by_stack_size(root: Path) -> None:
    for name, function, objective in (
        ("moving-drops", "flow/count_unit", "tbs_flow"),
        ("item-merging", "merging/sum_item", "tbs_merge"),
    ):
        assert commands(arena(root, name), function) == [
            f"execute store result score #stack {objective} run data get entity @s Item.count",
            f"scoreboard players operation #units {objective} += #stack {objective}",
        ]


@pytest.mark.parametrize(
    ("scenario", "power", "enabled"),
    [("hopper-transfer", "stone", "true"), ("hopper-idle", "redstone_block", "false")],
)
def test_hopper_lanes_are_built_before_stocking(
    root: Path, scenario: str, power: str, enabled: str
) -> None:
    functions = arena(root, scenario)
    build = commands(functions, "build")
    spawn = commands(functions, "spawn")
    assert build[:2] == [
        "fill -20 272 -20 20 272 20 minecraft:stone",
        "fill -20 273 -20 20 276 20 minecraft:air",
    ]
    assert len(build) == 2 + 3 * 64 + 1
    assert len(spawn) == 1 + 64 + 1
    cells = [(x, z) for x in range(-18, 22, 5) for z in range(-18, 22, 5)]
    for index, (x, z) in enumerate(cells):
        start = 2 + 3 * index
        assert build[start : start + 3] == [
            f"setblock {x - 1} 273 {z} minecraft:{power}",
            f"setblock {x + 1} 273 {z} minecraft:barrel",
            f"setblock {x} 273 {z} minecraft:hopper[facing=east,enabled={enabled}]",
        ]
        barrel = spawn[1 + index]
        assert barrel.startswith(f"setblock {x} 274 {z} minecraft:barrel")
        assert barrel.count('id:"minecraft:cobblestone",count:64') == 24
    assert HopperTransfer.bank.expected_counts() == {
        "hopper_cells": 64,
        "hopper_stock": 98304,
    }


def test_hopper_checks_detect_losses_disabled_lanes_and_stalls() -> None:
    empty = dict(
        hopper_cells=64, hopper_stock=98304, hopper_transferred=0, hopper_receivers=0
    )
    active = dict(empty, hopper_transferred=640, hopper_receivers=64)
    moved = dict(active, hopper_transferred=1280)

    def validate(name: str, before: dict[str, int], after: dict[str, int]) -> None:
        case = tick_scenario(name)
        start = Snapshot(0, empty)
        warm = Snapshot(7200, before)
        end = Snapshot(9600, after)
        for sample in (start, warm, end):
            case.validate(sample)
        case.validate_run(start, warm, end, True)

    validate("hopper-idle", empty, empty)
    validate("hopper-transfer", active, moved)
    with pytest.raises(ValueError, match="Locked hopper"):
        validate("hopper-idle", empty, active)
    with pytest.raises(ValueError, match="Locked hopper"):
        validate("hopper-idle", empty, dict(empty, hopper_receivers=1))
    with pytest.raises(ValueError, match="Missing hopper"):
        incomplete = dict(hopper_stock=98304, hopper_cells=64)
        HopperTransfer().validate(Snapshot(0, incomplete))
    for invalid in (
        active,
        dict(moved, hopper_receivers=63),
        dict(moved, hopper_stock=98303),
        dict(moved, hopper_cells=63),
    ):
        with pytest.raises(ValueError):
            validate("hopper-transfer", active, invalid)


def test_merging_requires_conserved_units_and_progress() -> None:
    case = tick_scenario("item-merging")

    def wave(ticks: int, spawned: int, entities: int) -> Snapshot:
        return Snapshot(
            ticks,
            dict(
                merge_cells=36,
                merge_spawned=spawned,
                merge_entities=entities,
                merge_units=spawned,
                merge_collapsed=spawned - entities,
            ),
        )

    initial = wave(0, 432, 432)
    warmup = wave(7200, 39312, 720)
    measured = wave(9600, 52272, 1152)
    for sample in (initial, warmup, measured):
        case.validate(sample)
    case.validate_run(initial, warmup, measured, True)
    with pytest.raises(ValueError, match="units were lost"):
        case.validate(Snapshot(9600, dict(measured.counts, merge_units=52271)))
    with pytest.raises(ValueError, match="did not progress"):
        case.validate_run(initial, warmup, wave(9600, 39312, 720), True)


def test_combined_waits_for_the_bridge_player() -> None:
    console = Mock()
    tick_scenario("combined").start(console)
    join, start = console.query.call_args_list
    assert join.args[0].endswith("bridge/player")
    assert "TaktTempt joined" in join.args[1]
    assert start.args[0].endswith("bridge/start")
