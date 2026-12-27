"""Exercise discovery with real modules in a repo-local temporary package"""

from collections.abc import Iterator
from importlib import import_module
import sys
from unittest.mock import patch
from pathlib import Path
from tempfile import TemporaryDirectory
from types import ModuleType

import pytest

from tools.benchmark.discovery import discover
from tools.server.config import LOCAL


IMPLEMENTATION = """
from tools.benchmark.scenario import Scenario

class Example(Scenario):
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


def test_reserved_name_fails_before_import(package: ModuleType) -> None:
    write(package, "moving_drops.py", "raise RuntimeError()")
    with pytest.raises(ValueError, match="duplicate benchmark name"):
        discover(package, reserved={"moving-drops"})
