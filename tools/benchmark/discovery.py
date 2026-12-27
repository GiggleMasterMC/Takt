"""Resolve public benchmark modules to CLI names before starting a server"""

from collections.abc import Collection
from importlib import import_module
from inspect import isabstract, signature
from pathlib import Path
import re
from types import ModuleType

from tools import scenarios
from tools.benchmark.metrics import validate_metrics
from tools.benchmark.scenario import PROBE_FLAGS, Scenario, TickMode


def scenario_type(module: ModuleType) -> type[Scenario]:
    classes = {
        value
        for value in vars(module).values()
        if isinstance(value, type)
        and value.__module__ == module.__name__
        and issubclass(value, Scenario)
        and not isabstract(value)
    }
    if len(classes) != 1:
        raise ValueError(
            f"{module.__name__}: expected one concrete Scenario, found {len(classes)}"
        )
    cls = classes.pop()
    try:
        signature(cls).bind()
    except TypeError as error:
        raise ValueError(
            f"{module.__name__}: scenario must accept no arguments"
        ) from error
    if cls.mode not in tuple(TickMode):
        raise ValueError(f"{module.__name__}: invalid tick mode {cls.mode!r}")
    for probe in cls.probes:
        if probe not in PROBE_FLAGS:
            raise ValueError(f"{module.__name__}: unknown benchmark probe {probe!r}")
    try:
        validate_metrics(cls.metrics)
    except ValueError as error:
        raise ValueError(f"{module.__name__}: {error}") from error
    return cls


def discover(
    package: ModuleType = scenarios, *, reserved: Collection[str] = ()
) -> dict[str, type[Scenario]]:
    found: dict[str, type[Scenario]] = {}
    root = Path(package.__path__[0])
    for path in sorted(root.glob("*.py")):
        if path.name.startswith("_"):
            continue
        if not re.fullmatch(r"[a-z][a-z0-9]*(?:_[a-z0-9]+)*", path.stem):
            raise ValueError(
                f"{path.name}: expected a lowercase scenario filename like piston_farm.py"
            )
        name = path.stem.replace("_", "-")
        if name in reserved or name in found:
            raise ValueError(f"{path.name}: duplicate benchmark name {name!r}")
        try:
            module = import_module(f"{package.__name__}.{path.stem}")
        except Exception as error:
            raise ValueError(f"Cannot import scenario {path.name}: {error}") from error
        found[name] = scenario_type(module)
    return found
