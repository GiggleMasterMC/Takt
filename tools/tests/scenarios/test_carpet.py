"""Carpet login and explicit integration failure reasons"""

import pytest

from tools.server import Server
from tools.takt import FeatureStatus, Takt
from tools.tests.session import Case, Session


NETWORK = "fabric-networking-api-v1"
FEATURE = "integration.carpet"
CASES = (
    (Case("with-carpet"), FeatureStatus(True, "default")),
    (
        Case("no-carpet", mods=("fabric-api",), exclude=("carpet",)),
        FeatureStatus(False, "missing carpet"),
    ),
    (
        Case(
            "no-networking",
            mods=("carpet",),
            enable=(FEATURE,),
            exclude=("fabric-api", NETWORK),
            expected=((FEATURE, FeatureStatus(False, f"missing {NETWORK}")),),
        ),
        FeatureStatus(False, f"missing {NETWORK}"),
    ),
    (Case("disabled", disable=(FEATURE,)), FeatureStatus(False, "config")),
)


@pytest.mark.parametrize("case, expected", CASES, ids=[case.name for case, _ in CASES])
def test_carpet(server: Server, session: Session, expected: FeatureStatus) -> None:
    console = session.start("carpet.log")
    assert Takt(server).status(FEATURE) == expected
    console.wait_for("Initialize the Fabric packet context for Carpet players")
    if expected.enabled:
        server.spawn_player("LocalCarpet")
        server.connect("LocalLogin")
        players = console.query("list", "players online").string
        assert "LocalCarpet" in players and "LocalLogin" in players, players
