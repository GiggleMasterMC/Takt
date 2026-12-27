"""Run the selected Fabric scenarios against isolated JVMs"""

from collections.abc import Generator
from pathlib import Path

import pytest

from tools.environment import Environment, ModSelection
from tools.matrix import LIBS, Matrix, ModSet, environments, fixture_path, local_path
from tools.server import Fixture, Server, ServerConfig
from tools.server.config import LOCAL, SERVER_JAR, java_executable
from tools.tests.session import Case, Session
from tools.variant import ResolvedVariant, Variant


def pytest_addoption(parser: pytest.Parser) -> None:
    group = parser.getgroup("takt")
    group.addoption("--takt-fixture", default="modpack")
    group.addoption("--takt-output", default=str(LOCAL / "results/tests"))
    group.addoption("--takt-build", type=Path)
    group.addoption("--keep-server", action="store_true")
    group.addoption("--matrix", action="store_true")
    group.addoption("--with-spark", action="store_true")
    group.addoption("--with-mod", action="append", default=[])
    group.addoption("--without-mod", action="append", default=[])


def pytest_generate_tests(metafunc: pytest.Metafunc) -> None:
    if "environment" in metafunc.fixturenames:
        config = metafunc.config
        include: list[str] = config.getoption("with_mod") or []
        exclude: list[str] = config.getoption("without_mod") or []
        selection = ModSelection.minimal(*include).without(*exclude)
        choices = environments(selection, bool(config.getoption("matrix")))
        metafunc.parametrize("environment", choices, ids=[e.name for e in choices])


def load_matrix(pytestconfig: pytest.Config) -> Matrix:
    source = fixture_path(str(pytestconfig.getoption("takt_fixture")))
    if not (source / SERVER_JAR).is_file() or not (source / "eula.txt").is_file():
        raise ValueError(
            f"Expected an installed Fabric server with eula.txt in {source}"
        )
    return Matrix.load(source)


@pytest.fixture(scope="session")
def config() -> ServerConfig:
    return ServerConfig(
        java=java_executable(),
        memory=1536,
        view_distance=3,
        simulation_distance=3,
        jvm=("-Xms256m", "-XX:ActiveProcessorCount=4"),
    )


def resolve_case(
    pytestconfig: pytest.Config, matrix: Matrix, environment: Environment, case: Case
) -> tuple[ModSet, ResolvedVariant]:
    selection = environment.mods.with_mods(*case.mods).without(*case.exclude)
    selected = matrix.resolve(
        Environment(environment.name, selection),
        probe=LIBS / "takt-test-probe.jar",
        testing=True,
    )
    jar: Path | None = pytestconfig.getoption("takt_build")
    base = Variant.from_jar(jar) if jar else Variant.current()
    variant = base.enable(*case.enable).disable(*case.disable).resolve()
    return selected, variant


def pytest_report_collectionfinish(
    config: pytest.Config, items: list[pytest.Item]
) -> list[str]:
    if not config.getoption("collectonly"):
        return []
    starts = 0
    lines: list[str] = []
    try:
        matrix = load_matrix(config)
        for item in items:
            if not isinstance(item, pytest.Function):
                continue
            params = item.callspec.params
            env, case = params["environment"], params["case"]
            if not isinstance(env, Environment) or not isinstance(case, Case):
                raise ValueError(f"Invalid scenario parameters for {item.name}")
            selected, variant = resolve_case(config, matrix, env, case)
            starts += case.starts
            changes = " ".join(f"{o.id}={o.enabled}" for o in variant.overrides)
            lines.append(
                f"{item.name}  {', '.join(selected.required)}  {changes}".rstrip()
            )
    except (OSError, ValueError) as error:
        raise pytest.UsageError(str(error)) from error
    return [*lines, f"{len(lines)} cases, {starts} JVMs including restarts"]


@pytest.fixture(scope="session")
def matrix(pytestconfig: pytest.Config) -> Matrix:
    return load_matrix(pytestconfig)


@pytest.fixture
def session(
    case: Case,
    environment: Environment,
    matrix: Matrix,
    config: ServerConfig,
    pytestconfig: pytest.Config,
) -> Generator[Session]:
    selected, variant = resolve_case(pytestconfig, matrix, environment, case)
    fixture = Fixture(matrix.fixture, ("libraries", "versions", "eula.txt"))
    output = (
        local_path(Path(str(pytestconfig.getoption("takt_output"))))
        / environment.name
        / case.name
    )
    with Server(
        fixture,
        config,
        results=output,
        keep=bool(pytestconfig.getoption("keep_server")),
    ) as instance:
        selected.install(instance.directory, variant)
        instance.properties["white-list"] = "false"
        yield Session(instance, case, selected, variant)


@pytest.fixture
def server(session: Session) -> Server:
    return session.server
