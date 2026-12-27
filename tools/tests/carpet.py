from tools.server import Player
from .setup import TestSetup, start_checked


def check_carpet(setup: TestSetup) -> None:
    cases = (
        ("with-carpet", ("spark",), (), "on (default)"),
        ("no-carpet", ("spark", "carpet"), (), "off (missing carpet)"),
        (
            "no-networking",
            ("spark", "fabric-api"),
            ("integration.carpet=true",),
            "off (missing fabric-networking-api-v1)",
        ),
        ("disabled", ("spark",), ("integration.carpet=false",), "off (config)"),
    )
    for name, omit, settings, expected in cases:
        with setup.scenario(name, omit=omit, settings=settings) as server:
            console = start_checked(server, "carpet.log")
            status = console.query(
                "takt status integration.carpet", "integration.carpet="
            ).string
            assert f"integration.carpet={expected}" in status, status
            console.wait_for("Initialize the Fabric packet context for Carpet players")
            if name == "with-carpet":
                Player("LocalCarpet").spawn(console)
                server.connect("LocalLogin")
                players = console.query("list", "players online").string
                assert "LocalCarpet" in players and "LocalLogin" in players, players
        print(f"CARPET_OK {name} {expected}", flush=True)
