import pytest

from tools.server import Server
from tools.tests.session import Case, Session


@pytest.mark.parametrize(
    "case", [Case("config", exclude=("spark",), starts=3)], ids=["config"]
)
def test_config(server: Server, session: Session) -> None:
    directory = server.directory
    path = directory / "config/takt.properties"
    path.parent.mkdir()
    original = b"# Local settings\r\n# mixin.spawning=true\r\ncustom=keep\r\nmixin.autosave=flase"
    path.write_bytes(original)
    console = session.start("config.log")
    initial = path.read_bytes()
    assert initial.startswith(original + b"\n")
    assert initial.count(b"# mixin.spawning=") == 1
    assert b"# integration.carpet=true" in initial
    console.send("takt status mixin.tnt")
    console.wait_for("[6/7] mixin.tnt=on (default)")
    console.wait_for("mixin.tnt.damage=on (default)")
    console.wait_for("mixin.tnt.rays=on (default)")
    console.wait_for("mixin.tnt.stacks=on (default)")
    console.wait_for("mixin.tnt.targets=off (default)")
    console.wait_for("mixin.tnt.visibility=on (default)")
    log = console.read_log()
    assert "Disabling mixin.autosave because its value 'flase' is invalid" in log
    console.send("takt status inactive")
    console.wait_for("mixin.autosave=off (invalid value)")
    console.send("takt status integration.spark")
    console.wait_for("integration.spark=off (missing spark)")
    console.send("takt status active")
    console.wait_for("mixin.spawning=on (default)")
    console.send("takt config check")
    console.wait_for('mixin.autosave off -> off (Invalid value "flase")')

    updated = initial.replace(b"flase", b"true")
    path.write_bytes(updated)
    before = console.log_position()
    console.send("takt config check")
    console.wait_for("Takt next restart")
    console.wait_for("mixin.autosave off -> on (config)")
    console.send("takt status mixin.autosave")
    console.wait_for("mixin.autosave=off (invalid value)")
    console.wait_for("Spread periodic player saves")
    output = console.read_log(before)
    assert "integration.spark" not in output and "mixin.spawning" not in output, output
    assert path.read_bytes() == updated
    console.send("takt status rule.netherfarm")
    console.wait_for("rule.netherfarm=off (default)")
    updated += b"mixin.tnt.damage=false\nmixin.tnt.rays=false\nmixin.tnt.stacks=false\nrule.netherfarm=true\n"
    path.write_bytes(updated)
    console.send("takt config check")
    console.wait_for("[3/7] mixin.tnt")
    console.wait_for("mixin.tnt.damage on -> off (config)")
    console.wait_for("mixin.tnt.rays on -> off (config)")
    console.wait_for("mixin.tnt.stacks on -> off (config)")
    console.wait_for("rule.netherfarm off -> off (missing takt/farms directory)")
    farm = path.parent / "takt/farms/gold.properties"
    farm.parent.mkdir(parents=True)
    station = (
        "dimension=minecraft:the_nether\ncenterX=0\ncenterZ=0\nbelowRoofPercent=5\n"
    )
    farm.write_text(station + "roofY=bad\n", encoding="utf-8")
    console.send("takt config check")
    console.wait_for("rule.netherfarm off -> off (gold.properties: invalid roofY)")
    farm.write_text(station + "roofY=auto\n", encoding="utf-8")
    console.send("takt config check")
    console.wait_for("rule.netherfarm off -> on (config)")
    server.stop()
    console = session.start("config-restart.log")
    assert path.read_bytes() == updated
    console.send("takt status")
    console.wait_for("mixin.autosave=on (config)")
    console.wait_for("[3/7] mixin.tnt=on (default)")
    console.wait_for("mixin.tnt.damage=off (config)")
    console.wait_for("mixin.tnt.rays=off (config)")
    console.wait_for("mixin.tnt.stacks=off (config)")
    console.wait_for("mixin.tnt.visibility=on (default)")
    console.wait_for("Takt autosaves:")
    console.send("takt config check")
    console.wait_for("No pending changes")
    assert path.read_bytes() == updated
    console.send("takt status rule.netherfarm")
    console.wait_for("rule.netherfarm=on (config)")
    farm.write_text(station + "roofY=191\n", encoding="utf-8")
    console.send("takt config check")
    console.wait_for("rule.netherfarm on -> on (settings changed)")
    updated += b"mixin.spawning=maybe\nmixin.tnt=false\nmixin.tnt.targets=true\n"
    path.write_bytes(updated)
    farm.write_text(station + "roofY=bad\n", encoding="utf-8")
    before = console.log_position()
    console.send("takt config check")
    console.wait_for('mixin.spawning on -> off (Invalid value "maybe")')
    console.wait_for("[0/7] mixin.tnt on -> off (config)")
    console.wait_for("mixin.tnt.targets off -> off (mixin.tnt disabled)")
    console.wait_for("rule.netherfarm on -> off (gold.properties: invalid roofY)")
    console.send("takt status mixin.spawning")
    console.wait_for("mixin.spawning=on (default)")
    console.send("takt status rule.netherfarm")
    console.wait_for("rule.netherfarm=on (config)")
    preview = console.read_log(before)
    assert "Disabling mixin.spawning" not in preview, preview
    assert "Disabling rule.netherfarm" not in preview, preview
    server.stop()
    console = session.start("config-invalid-restart.log")
    assert path.read_bytes() == updated
    console.send("takt status mixin.tnt")
    console.wait_for("[0/7] mixin.tnt=off (config)")
    console.wait_for("mixin.tnt.damage=off (mixin.tnt disabled)")
    console.wait_for("mixin.tnt.targets=off (mixin.tnt disabled)")
    console.wait_for("mixin.tnt.visibility=off (mixin.tnt disabled)")
    console.send("takt status mixin.spawning")
    console.wait_for("mixin.spawning=off (invalid value)")
    console.send("takt status rule.netherfarm")
    console.wait_for("rule.netherfarm=off (gold.properties: invalid roofY)")
    console.send("takt config check")
    console.wait_for('mixin.spawning off -> off (Invalid value "maybe")')
    log = console.read_log()
    warning = "Disabling mixin.spawning because its value 'maybe' is invalid"
    assert log.count(warning) == 1
    assert log.count("Disabling rule.netherfarm because of invalid settings") == 1
    server.stop()
    print(
        "CONFIG_OK invalid override, preview, restart and preserved settings",
        flush=True,
    )
