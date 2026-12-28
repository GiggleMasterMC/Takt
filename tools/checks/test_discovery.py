"""Exercise discovery with real modules in a repo-local temporary package"""

from collections.abc import Iterator
from importlib import import_module
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
from types import ModuleType
from unittest.mock import patch
from zipfile import ZipFile

import pytest

from tools import scenarios
from tools.benchmark import cli, runner
from tools.benchmark.discovery import catalog, discover, tick_scenario
from tools.checks.test_variant import build
from tools.server.config import LOCAL


IMPLEMENTATION = """
from tools.benchmark.metrics import Metric, Role, Source
from tools.benchmark.scenario import Scenario

class Example(Scenario):
    metrics = (Metric("work", "items", Role.WORK, Source.DELTA),)
    def build(self, pack):
        pass

    def validate(self, sample):
        pass
"""


@pytest.fixture
def package() -> Iterator[ModuleType]:
    LOCAL.mkdir(exist_ok=True)
    with TemporaryDirectory(dir=LOCAL) as directory:
        root = Path(directory)
        (root / "__init__.py").touch()
        with patch.object(sys, "path", [str(root.parent), *sys.path]):
            yield import_module(root.name)
        for key in tuple(sys.modules):
            if key == root.name or key.startswith(root.name + "."):
                del sys.modules[key]


def write(package: ModuleType, name: str, code: str) -> None:
    (Path(package.__path__[0]) / name).write_text(code, encoding="utf-8")


def test_only_local_concrete_classes_supply_ids(package: ModuleType) -> None:
    write(package, "_ignore.py", "raise RuntimeError('private')")
    write(package, "z_lane.py", IMPLEMENTATION)
    write(
        package,
        "a_lane.py",
        """from .z_lane import Example as Imported
from tools.benchmark.scenario import Scenario

class Partial(Scenario):
    pass
"""
        + IMPLEMENTATION,
    )
    found = discover(package)
    assert list(found) == ["a-lane", "z-lane"]
    assert found["a-lane"].__module__ == f"{package.__name__}.a_lane"


@pytest.mark.parametrize(
    ("code", "reason"),
    [
        ("", "found 0"),
        (IMPLEMENTATION + "class Extra(Example): pass", "found 2"),
        (IMPLEMENTATION + "    def __init__(self, arg): pass", "no arguments"),
        (IMPLEMENTATION + "    probes = ('a','a')", "Duplicate probe ID"),
        (IMPLEMENTATION + "    mode = 'sprint'", "invalid tick mode"),
        (IMPLEMENTATION + "    metrics = ()", "at least one work metric"),
        (IMPLEMENTATION + "    metrics = metrics * 2", "Duplicate metric"),
        ("raise RuntimeError('broken import')", "broken import"),
    ],
)
def test_invalid_module_names_the_source(
    package: ModuleType, code: str, reason: str
) -> None:
    write(package, "broken.py", code)
    with pytest.raises(ValueError, match=f"broken.*{reason}"):
        discover(package)


def test_invalid_id_fails_before_import(package: ModuleType) -> None:
    write(package, "bad__name.py", "raise RuntimeError()")
    with pytest.raises(ValueError, match="bad__name.py.*lowercase"):
        discover(package)


def test_duplicate_module_across_package_roots(package: ModuleType) -> None:
    write(package, "lane.py", IMPLEMENTATION)
    other = Path(package.__path__[0]) / "other"
    other.mkdir()
    (other / "lane.py").write_text("raise RuntimeError()", encoding="utf-8")
    with (
        patch.object(package, "__path__", [*package.__path__, str(other)]),
        pytest.raises(ValueError, match="duplicate benchmark name"),
    ):
        discover(package)


def test_one_file_supplies_plan_mods_and_datapack(
    package: ModuleType, capsys: pytest.CaptureFixture[str]
) -> None:
    write(
        package,
        "new_lane.py",
        """
from tools.scenarios.pistons import Pistons
from tools.fixtures.pistons import PistonLayout

class NewLane(Pistons):
    requires = ("lithium",)
    layout = PistonLayout(sticky_blocks=2)
""",
    )
    root = Path(package.__path__[0])
    mods = root / "mods"
    mods.mkdir()
    with ZipFile(mods / "lithium.jar", "w") as archive:
        archive.writestr("fabric.mod.json", '{"id":"lithium"}')
    probe = root / "probe.jar"
    with ZipFile(probe, "w") as archive:
        archive.writestr("fabric.mod.json", '{"id":"takt_benchmark_probe"}')
        archive.writestr("taktbench-probes.json", '{"samples":[],"replays":[]}')
    jar = build(root / "takt.jar", "mixin.pistonmovement")
    args = [
        "new-lane",
        "--plan",
        "--fixture",
        str(root),
        "--build",
        str(jar),
        "--probe",
        str(probe),
        "--java",
        sys.executable,
    ]
    catalog.cache_clear()
    try:
        with (
            patch.object(scenarios, "__path__", [str(root), *scenarios.__path__]),
            patch.object(runner, "run") as run,
        ):
            assert cli.execute("bench", args) == 0
            plan = capsys.readouterr().out
            assert "mixin.pistonmovement=False" in plan
            assert "mixin.pistonmovement=True" in plan
            assert "Lithium=True" in plan
            assert "7200 + 2400 ticks (sprint)" in plan
            assert cli.execute("bench", args) == 0
            assert capsys.readouterr().out == plan
            assert "A B B A" in plan or "B A A B" in plan
            for order in ("ABBA", "BAAB", "AAAA", "BBBB"):
                assert cli.execute("bench", [*args, "--order", order]) == 0
                assert " ".join(order) in capsys.readouterr().out
            with pytest.raises(SystemExit):
                cli.execute("bench", [*args, "--order", "ABAB"])
            assert cli.execute("bench", [*args, "--no-feature"]) == 0
            assert "without Takt" in capsys.readouterr().out
            with pytest.raises(ValueError, match="lithium"):
                cli.execute("bench", [*args, "--without", "lithium"])
            with pytest.raises(ValueError, match="requires sprint"):
                cli.execute("bench", [*args, "--no-sprint"])
            cli.execute(
                "bench",
                [*args, "--load", "sticky-blocks=1", "--load", "sticky-blocks=5"],
            )
            plan = capsys.readouterr().out
            assert "sticky-blocks-1" in plan and "sticky-blocks-5" in plan
            assert "8 measured JVMs" in plan
            chosen = tick_scenario("new-lane").with_load(5)
            chosen.write_pack(root / "five")
            generated = (
                root / "five/data/takt_stress/function/build.mcfunction"
            ).read_text(encoding="utf-8")
            assert generated.count("minecraft:slime_block") == 40
            assert generated.count("minecraft:honey_block") == 40
            for bad in ("sticky-blocks=11", "unknown=2", "sticky-blocks=-1"):
                with pytest.raises(ValueError):
                    cli.execute("bench", [*args, "--load", bad])
            with pytest.raises(ValueError, match="Duplicate load"):
                cli.execute(
                    "bench",
                    [*args, "--load", "sticky-blocks=1", "--load", "sticky-blocks=1"],
                )
            run.assert_not_called()
            pack = root / "pack"
            tick_scenario("new-lane").write_pack(pack)
            commands = (pack / "data/takt_stress/function/build.mcfunction").read_text(
                encoding="utf-8"
            )
            assert commands.count("minecraft:slime_block") == 16
            assert commands.count("minecraft:honey_block") == 16
    finally:
        catalog.cache_clear()
        sys.modules.pop("tools.scenarios.new_lane", None)
