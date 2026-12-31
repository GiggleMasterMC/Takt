"""Exercise every shipped benchmark through discovery"""

import json
from pathlib import Path
import re
from tempfile import TemporaryDirectory

import pytest

from tools.analysis.parity import EXPECTED
from tools.benchmark.discovery import catalog, tick_scenario
from tools.benchmark.inputs import world_digest
from tools.benchmark.metrics import Source, describe, parse_metrics, validate_counts
from tools.benchmark.scenario import Prepared, Scenario, TickMode
from tools.environment import ModSelection
from tools.server.config import LOCAL


@pytest.mark.parametrize("name", sorted(catalog()))
def test_definition(name: str) -> None:
    case = catalog()[name]
    assert case.description.strip()
    assert case.parity is None or case.parity in EXPECTED
    for sprint in (True, False):
        mode = TickMode.SPRINT if sprint else TickMode.NORMAL
        if case.mode in (mode, TickMode.FLEXIBLE) or (
            not sprint and case.mode in (TickMode.PACED_SCAN, TickMode.COMPLETION)
        ):
            case.validate_mode(sprint)
        else:
            with pytest.raises(ValueError, match="requires"):
                case.validate_mode(sprint)

    inventory = {mod: Path(f"{mod}.jar") for mod in case.requires}
    assert len(inventory) == len(case.requires)
    selection = ModSelection.pack().with_mods(*case.requires)
    assert selection.resolve(inventory) == inventory
    for mod in case.requires:
        with pytest.raises(ValueError, match="Missing fixture mods"):
            selection.resolve({k: v for k, v in inventory.items() if k != mod})


@pytest.mark.parametrize("name", sorted(catalog()))
def test_metrics(name: str) -> None:
    metrics = catalog()[name].metrics
    saved = json.loads(json.dumps(describe(metrics)))
    assert parse_metrics(saved) == metrics
    with pytest.raises(ValueError, match="Duplicate metric"):
        parse_metrics([*saved, saved[0]])
    counts = {m.name: 0 for m in metrics if m.source is not Source.PROBE}
    validate_counts(metrics, counts)
    for key in counts:
        with pytest.raises(ValueError, match="missing"):
            validate_counts(metrics, {k: 0 for k in counts if k != key})


@pytest.mark.parametrize(
    "name", sorted(name for name, cls in catalog().items() if issubclass(cls, Scenario))
)
def test_datapack(name: str) -> None:
    case = tick_scenario(name)
    LOCAL.mkdir(exist_ok=True)
    with TemporaryDirectory(dir=LOCAL) as directory:
        first, second = Path(directory) / "first", Path(directory) / "second"
        case.write_pack(first)
        tick_scenario(name).write_pack(second)
        assert world_digest(first) == world_digest(second)
        assert (first / "pack.mcmeta").is_file()
        root = first / "data" / case.namespace / "function"
        functions = {
            path.relative_to(root).with_suffix("").as_posix(): path.read_text(
                encoding="utf-8"
            )
            for path in root.rglob("*.mcfunction")
        }

    required = {"loaded", "build", "spawn"}
    if isinstance(case, Prepared):
        required.update(("load_sites", "objectives", "start"))
        counters = {action.name for action in case.actions}
        assert len(counters) == len(case.actions)
        for action in case.actions:
            assert f"objectives add {action.objective} " in functions["objectives"]
    else:
        required.update(("load", "counts"))
        counters = set(re.findall(r"\bcounts\.(\w+)", functions["counts"]))
    for commands in functions.values():
        required.update(
            re.findall(rf"\bfunction {re.escape(case.namespace)}:([\w./-]+)", commands)
        )
        for delay in re.findall(r"schedule function \S+ (-?\d+)t\b", commands):
            assert int(delay) > 0
    assert required <= functions.keys()
    for function in required:
        assert functions[function].strip(), function

    assert counters == {m.name for m in case.metrics if m.source is not Source.PROBE}
