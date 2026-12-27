"""Run the Takt integration tests on an isolated local server"""

import argparse
from enum import Enum
from pathlib import Path

from tools.server.config import LOCAL
from .autosave import check_save_rotation, check_staggered
from .carpet import check_carpet
from .config import check_config
from .registration import check_registration
from .setup import TestSetup


class Scenario(Enum):
    SAVE = "save"
    ALL = "all"
    CARPET = "carpet"
    CONFIG = "config"
    REGISTRATION = "registration"
    STAGGERED = "staggered"
    VANILLA = "vanilla-periodic"
    FORCE_FAILURE = "force-failure"


class Arguments(argparse.Namespace):
    source: Path
    output: Path
    scenario: Scenario
    keep_server: bool
    with_spark: bool
    without_autosave: bool
    without_diagnostics: bool


def parse_arguments() -> Arguments:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "source",
        type=Path,
        help="Local Fabric server with the Takt and test probe JARs",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=LOCAL / "results/tests",
        help="Directory for test logs",
    )
    parser.add_argument("--keep-server", action="store_true")
    modes = parser.add_mutually_exclusive_group()
    parser.set_defaults(scenario=Scenario.SAVE)
    for scenario in Scenario:
        if scenario != Scenario.SAVE:
            modes.add_argument(
                f"--{scenario.value}",
                dest="scenario",
                action="store_const",
                const=scenario,
            )
    parser.add_argument("--with-spark", action="store_true")
    parser.add_argument("--without-autosave", action="store_true")
    parser.add_argument("--without-diagnostics", action="store_true")
    args = parser.parse_args(namespace=Arguments())
    registration = args.with_spark or args.without_autosave or args.without_diagnostics
    if registration and args.scenario not in (Scenario.REGISTRATION, Scenario.ALL):
        parser.error("Registration options require --registration or --all")
    return args


def run_registration(setup: TestSetup, args: Arguments) -> None:
    settings: list[str] = []
    if args.without_autosave:
        settings.append("mixin.autosave=false")
    if args.without_diagnostics:
        settings.append("mixin.diagnostics=false")
    with setup.scenario("registration", omit=(), settings=tuple(settings)) as instance:
        check_registration(
            instance,
            args.with_spark,
            not args.without_autosave,
            not args.without_diagnostics,
        )
    if args.scenario == Scenario.ALL and not args.without_diagnostics:
        with setup.scenario(
            "no-diagnostics", settings=("mixin.diagnostics=false",)
        ) as instance:
            check_registration(
                instance,
                expect_spark=False,
                expect_autosave=True,
                expect_diagnostics=False,
            )


def main() -> None:
    args = parse_arguments()
    setup = TestSetup.load(
        args.source, args.output, with_spark=args.with_spark, keep=args.keep_server
    )
    scenario = args.scenario
    if scenario in (Scenario.ALL, Scenario.CARPET):
        check_carpet(setup)
    if scenario in (Scenario.ALL, Scenario.CONFIG):
        with setup.scenario("config") as instance:
            check_config(instance)
    if scenario in (Scenario.ALL, Scenario.REGISTRATION):
        run_registration(setup, args)
    if scenario in (Scenario.ALL, Scenario.STAGGERED):
        with setup.scenario("staggered") as instance:
            check_staggered(instance, expect_staggered=True)
    if scenario in (Scenario.ALL, Scenario.VANILLA):
        with setup.scenario("vanilla", settings=("mixin.autosave=false",)) as instance:
            check_staggered(instance, expect_staggered=False)
    if scenario in (Scenario.ALL, Scenario.FORCE_FAILURE):
        with setup.scenario("forced-failure") as instance:
            check_save_rotation(instance, test_failure=True)
    if scenario == Scenario.SAVE:
        with setup.scenario("save") as instance:
            check_save_rotation(instance, test_failure=False)


if __name__ == "__main__":
    main()
