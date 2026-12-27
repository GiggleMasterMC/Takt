from tools.server import Server
from .setup import start_checked


def check_registration(
    server: Server,
    expect_spark: bool,
    expect_autosave: bool,
    expect_diagnostics: bool,
) -> None:
    directory = server.directory
    console = start_checked(server, "registration.log")
    before = console.log_position()
    console.query("takt status", r"Takt features \|")
    console.send("takt sample status")
    console.query("takt extensions takt_test probe", "Takt test command active")
    output = console.read_log(before)

    spark_state = "on (default)" if expect_spark else "off (missing spark)"
    autosave_state = "on (default)" if expect_autosave else "off (config)"
    assert f"integration.spark={spark_state}" in output, output
    assert f"mixin.autosave={autosave_state}" in output, output
    assert ("Spark:" in output) == expect_spark, output
    assert ("Takt autosaves:" in output) == expect_autosave, output
    assert "Takt test extension active" in output, output
    if expect_diagnostics:
        assert "No Takt sample has been recorded" in output, output
        console.query("takt sample start 12000 templates", "Takt sample scheduled")
        console.query("tick sprint 4", "Sprint completed")
        console.query("takt sample status", r"Takt sample recording: [1-9]\d*/12000")
    else:
        assert "mixin.diagnostics=off (config)" in output, output
        assert "takt sample status" in output and "<--[HERE]" in output, output
        assert "No Takt sample has been recorded" not in output, output
    assert "A Takt status contribution is unavailable" not in output, output
    assert "mixin.blockcontacts=" in output and "mixin.spawning=" in output, output
    assert (directory / "config" / "takt.properties").is_file()
    server.stop()
    if expect_diagnostics:
        assert "SAMPLER_SHUTDOWN_OK" in console.read_log(), console.log
    print(
        f"REGISTRATION_OK Spark={expect_spark} autosave={expect_autosave} diagnostics={expect_diagnostics}",
        flush=True,
    )
