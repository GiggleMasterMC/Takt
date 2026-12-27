"""Run a local Takt scenario, compare variants or inspect a result"""

import argparse
from pathlib import Path
import sys


def run_tests(argv: list[str]) -> int:
    import pytest

    scenarios = Path(__file__).parent / "tests/scenarios"
    parser = argparse.ArgumentParser(prog="python -m tools test")
    parser.add_argument(
        "scenario",
        choices=["all", *sorted(path.stem[5:] for path in scenarios.glob("test_*.py"))],
        default="all",
        nargs="?",
    )
    parser.add_argument("--fixture", default="modpack")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--build", type=Path)
    parser.add_argument(
        "--with", dest="include", action="append", default=[], metavar="MOD"
    )
    parser.add_argument(
        "--without", dest="exclude", action="append", default=[], metavar="MOD"
    )
    for option in ("matrix", "plan", "keep-server", "with-spark"):
        parser.add_argument(f"--{option}", action="store_true")
    args = parser.parse_args(argv)
    path = (
        scenarios if args.scenario == "all" else scenarios / f"test_{args.scenario}.py"
    )
    options = [str(path), "-q", "--tb=short", f"--takt-fixture={args.fixture}"]
    for key in ("output", "build"):
        if value := getattr(args, key):
            options.append(f"--takt-{key}={value}")
    for key in ("matrix", "keep_server", "with_spark"):
        if getattr(args, key):
            options.append("--" + key.replace("_", "-"))
    for mod in args.include:
        options.append(f"--with-mod={mod}")
    for mod in args.exclude:
        options.append(f"--without-mod={mod}")
    if args.plan:
        options.append("--collect-only")
    return int(pytest.main(options))


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__, prog="python -m tools")
    parser.add_argument(
        "command", choices=("test", "bench", "replay", "report", "prepare")
    )
    command = parser.parse_args(argv[:1]).command
    if command == "test":
        return run_tests(argv[1:])
    if command == "report":
        from tools.analysis.cli import run_report

        return run_report(argv[1:])
    from tools.benchmark.cli import execute

    return execute(command, argv[1:])


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except (OSError, ValueError, RuntimeError, AssertionError) as error:
        sys.exit(f"Takt: {error}")
