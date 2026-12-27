"""Inspect saved results without loading the benchmark runner"""

import argparse
from pathlib import Path

from tools.matrix import local_path
from tools.server.config import LOCAL


def result_path(value: str) -> Path:
    return local_path(
        LOCAL / "results" / value if Path(value).name == value else Path(value)
    )


def run_report(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(prog="python -m tools report")
    parser.add_argument("result")
    parser.add_argument("--jfr-tool", type=Path)
    args = parser.parse_args(argv)
    path = result_path(args.result)
    if (path / "replays.json").exists():
        from tools.benchmark import replay

        replay.report(path)
        return 0
    if (path / "manifest.json").exists():
        from tools.benchmark.scenarios import vertical

        vertical.report(path)
        return 0
    from tools.analysis.report import report

    if (path / "benchmark.json").exists():
        return report(path, args.jfr_tool)
    children = sorted(path.glob("*/benchmark.json"))
    if not children:
        raise ValueError(f"No benchmark manifest under {path}")
    return max(report(child.parent, args.jfr_tool) for child in children)
