"""Check variant inputs and recorded startup state without launching Minecraft"""

from contextlib import redirect_stdout
from io import StringIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from time import perf_counter
import unittest
from unittest.mock import Mock
from zipfile import ZipFile

from tools.benchmark.cli import show_comparison
from tools.benchmark.inputs import FrozenInputs, verify_activation
from tools.benchmark.schedule import Comparison
from tools.environment import Environment, ModSelection
from tools.matrix import ModSet
from tools.server import Console, Server
from tools.server.config import LOCAL
from tools.takt import FeatureStatus, RuntimeState, Takt, loaded_mods
from tools.variant import FeatureOverride, Variant


def build(path: Path, *features: str | dict[str, object]) -> Path:
    specs = [
        {"id": item, "enabledByDefault": True} if isinstance(item, str) else item
        for item in features
    ]
    with ZipFile(path, "w") as archive:
        archive.writestr("fabric.mod.json", '{"id":"takt"}')
        archive.writestr("takt-features.json", json.dumps(specs))
    return path


class VariantTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))
        self.jar = build(self.root / "a.jar", "mixin.rays", "integration.lithium")
        self.base = Variant.from_jar(self.jar)

    def test_overrides_are_immutable_and_discovered_per_build(self) -> None:
        decision = self.base.enable("mixin.rays").disable("integration.lithium")
        self.assertIsNone(self.base.resolve().config)
        self.assertEqual(
            decision.resolve().config, b"integration.lithium=false\nmixin.rays=true\n"
        )
        other = Variant.from_jar(build(self.root / "b.jar", "mixin.other"))
        with self.assertRaisesRegex(ValueError, "Unknown feature"):
            other.enable("mixin.rays").resolve()
        with self.assertRaisesRegex(ValueError, "Duplicate override"):
            decision.disable("mixin.rays").resolve()
        with self.assertRaisesRegex(ValueError, "Duplicate feature"):
            Variant.from_jar(build(self.root / "bad.jar", "x", "x")).resolve()
        with self.assertRaisesRegex(ValueError, "without Takt"):
            Variant.without_takt().enable("mixin.rays")

    def test_install_replaces_inherited_settings_only_in_the_run(self) -> None:
        explicit = self.root / "custom.properties"
        data = b"# mixin.rays=true\r\n! note\r\nmixin.rays : false"
        explicit.write_bytes(data)
        original = Variant("custom", self.jar, config=explicit)
        resolved = original.resolve()
        self.assertEqual(resolved.overrides, (FeatureOverride("mixin.rays", False),))
        explicit.write_bytes(b"mixin.rays=true")
        for variant in (
            resolved,
            self.base.resolve(),
            Variant.without_takt().resolve(),
        ):
            run = self.root / variant.name
            config = run / "config/takt.properties"
            config.parent.mkdir(parents=True)
            config.write_bytes(b"mixin.rays=false")
            variant.install(run)
            self.assertEqual(
                (run / "mods/takt.jar").exists(), variant.build is not None
            )
            if variant.config is None:
                self.assertFalse(config.exists())
            else:
                self.assertEqual(config.read_bytes(), data)
        self.assertEqual(explicit.read_bytes(), b"mixin.rays=true")
        with self.assertRaisesRegex(ValueError, "complete config"):
            original.disable("mixin.rays")

    def test_bad_config_keys_and_values_are_rejected(self) -> None:
        config = self.root / "takt.properties"
        for data in (
            "mixin.rays=true\nmixin.rays=false",
            "mixin.typo=false",
            "mixin.rays=flase",
        ):
            config.write_text(data, encoding="utf-8")
            with self.subTest(data=data), self.assertRaises(ValueError):
                Variant("custom", self.jar, config=config).resolve()


class GroupTests(unittest.TestCase):
    GROUP = "mixin.sample"
    ON = "mixin.sample.fast"
    OFF = "mixin.sample.experimental"
    OTHER = "mixin.sample.unrelated"

    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))
        # A shared prefix is not a parent declaration
        jar = build(
            self.root / "group.jar",
            {"id": self.ON, "parent": self.GROUP, "enabledByDefault": True},
            self.GROUP,
            self.OTHER,
            {"id": self.OFF, "parent": self.GROUP, "enabledByDefault": False},
        )
        self.a = Variant.from_jar(jar, "A")
        self.b = Variant.from_jar(jar, "B")
        self.mods = ModSet(Environment("test", ModSelection.minimal()), ())

    def test_bad_group_metadata(self) -> None:
        for parent in ("unknown", "self", 42):
            jar = build(
                self.root / "bad.jar",
                {"id": "self", "enabledByDefault": True, "parent": parent},
            )
            with (
                self.subTest(parent=parent),
                self.assertRaisesRegex(ValueError, "parent"),
            ):
                Variant.from_jar(jar).resolve()
        jar = build(self.root / "bad.jar", {"id": "x", "enabledByDefault": "false"})
        with self.assertRaisesRegex(ValueError, "default"):
            Variant.from_jar(jar).resolve()

    def test_no_effective_change(self) -> None:
        for a, b in (
            (self.a, self.b.enable(self.ON).disable(self.OFF)),
            (self.a.disable(self.GROUP), self.b.disable(self.GROUP).enable(self.OFF)),
            (self.a.disable(self.GROUP), self.b.disable(self.ON)),
            (self.a, self.b.enable(self.OTHER)),
        ):
            with self.subTest(a=a, b=b), self.assertRaisesRegex(ValueError, "No build"):
                Comparison(a, b).resolve()

    def switch(self, key: str) -> FrozenInputs:
        pair = Comparison(self.a.disable(key), self.b.enable(key))
        return FrozenInputs(pair.resolve(), self.mods, {})

    def test_preview_expands_only_declared_children(self) -> None:
        pair = Comparison(self.a.disable(self.GROUP), self.b.enable(self.GROUP))
        with redirect_stdout(StringIO()) as output:
            show_comparison(pair)
        lines = output.getvalue().splitlines()
        self.assertIn(f"  {self.ON}=False", lines)
        self.assertIn(f"  {self.ON}=True", lines)
        self.assertEqual(lines.count(f"  {self.OFF}=False"), 2)
        self.assertNotIn(self.OTHER, output.getvalue())

    def test_disabled_group_blocks_a_child_comparison(self) -> None:
        jar = build(
            self.root / "disabled.jar",
            {"id": self.GROUP, "enabledByDefault": False},
            {"id": self.ON, "parent": self.GROUP, "enabledByDefault": True},
        )
        a = Variant.from_jar(jar, "A").disable(self.ON)
        b = Variant.from_jar(jar, "B").enable(self.ON)
        with self.assertRaisesRegex(ValueError, "group switches"):
            Comparison(a, b).resolve()
        left, right = Comparison(a.enable(self.GROUP), b.enable(self.GROUP)).resolve()
        self.assertEqual(right.enabled - left.enabled, {self.ON})

    def test_group_status_in_both_orders(self) -> None:
        inputs = self.switch(self.GROUP)
        a, b = inputs.variants
        self.assertEqual(a.enabled, {self.OTHER})
        self.assertEqual(b.enabled, {self.GROUP, self.ON, self.OTHER})
        blocked = FeatureStatus(False, self.GROUP + " disabled")
        default = FeatureStatus(True, "default")
        off = RuntimeState(
            {"takt": "1"},
            {
                self.GROUP: FeatureStatus(False, "config"),
                self.ON: blocked,
                self.OFF: blocked,
                self.OTHER: default,
            },
        )
        on = RuntimeState(
            {"takt": "1"},
            {
                self.GROUP: FeatureStatus(True, "config"),
                self.ON: default,
                self.OFF: FeatureStatus(False, "default"),
                self.OTHER: default,
            },
        )
        previous: dict[str, RuntimeState] = {}
        for variant, state in ((a, off), (b, on), (b, on), (a, off)):
            verify_activation(state, variant, inputs, previous, self.GROUP)
        wrong = RuntimeState(on.mods, {**on.features, self.OFF: default})
        with self.assertRaisesRegex(ValueError, self.OFF):
            verify_activation(wrong, b, inputs, {}, self.GROUP)
        drift = RuntimeState(
            on.mods, {**on.features, self.OTHER: FeatureStatus(False, "default")}
        )
        with self.assertRaisesRegex(ValueError, self.OTHER):
            verify_activation(drift, b, inputs, {"A": off}, self.GROUP)
        with self.assertRaisesRegex(ValueError, "Runtime changed"):
            verify_activation(drift, b, inputs, previous, self.GROUP)

    def test_child_switch_preserves_sibling_and_parent(self) -> None:
        inputs = self.switch(self.OFF)
        previous: dict[str, RuntimeState] = {}
        for variant, enabled in zip(inputs.variants, (False, True), strict=True):
            default = FeatureStatus(True, "default")
            states: dict[str, FeatureStatus] = {
                self.GROUP: default,
                self.ON: default,
                self.OFF: FeatureStatus(enabled, "config"),
                self.OTHER: default,
            }
            state = RuntimeState({"takt": "1"}, states)
            verify_activation(state, variant, inputs, previous, self.OFF)
            wrong = RuntimeState(
                state.mods, {**states, self.ON: FeatureStatus(False, "default")}
            )
            with self.assertRaisesRegex(ValueError, self.ON):
                verify_activation(wrong, variant, inputs, {}, self.OFF)


MODS = r"""[main/INFO]: Loading 4 mods:
    - fabric-api 0.1
       \-- fabric-networking-api-v1 6.4.6+abc
    - lithium 0.26.6
    - takt 0.1.5
[main/INFO]: Starting"""
HEADER = "Takt features | 1 active, 1 inactive"
ON = "integration.lithium=on (default)"
OFF = "mixin.rays=off (config)"


class Replay(Console):
    def __init__(self, *lines: str):
        super().__init__(Mock(), Path("unused"))
        self.lines = lines
        self.events.put((0, HEADER))
        self.events.put((0, "mixin.rays=on (default)"))

    def read_log(self, start: int = 0) -> str:
        return MODS

    def send(self, command: str) -> None:
        self.last_command = command
        for line in self.lines:
            self.events.put(
                (perf_counter(), f"[Server thread/INFO]: System chat: {line}")
            )
        self.events.put(None)


class RuntimeTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))
        jar = build(root / "test.jar", "integration.lithium", "mixin.rays")
        self.variant = Variant.from_jar(jar).disable("mixin.rays").resolve()

    def test_status_is_distinct_from_mod_presence_and_target_patch(self) -> None:
        server = Mock(spec=Server, console=Replay(HEADER, ON, OFF))
        state = RuntimeState.capture(server, self.variant)
        state.validate(self.variant, ["lithium", "fabric-networking-api-v1"], ["vmp"])
        self.assertEqual(state.mods["fabric-networking-api-v1"], "6.4.6+abc")
        self.assertTrue(state.features["integration.lithium"].enabled)
        self.assertEqual(state.features["mixin.rays"], FeatureStatus(False, "config"))
        self.assertIn("config", json.dumps(state.as_dict()))
        with self.assertRaisesRegex(ValueError, "vmp"):
            state.validate(self.variant, ["vmp"], [])
        with self.assertRaisesRegex(ValueError, "lithium"):
            state.validate(self.variant, [], ["lithium"])
        with self.assertRaisesRegex(ValueError, "takt"):
            state.validate(Variant.without_takt().resolve(), [], [])

    def test_negative_case_requires_the_exact_failure(self) -> None:
        key = "integration.lithium"
        variant = Variant("request", self.variant.build).enable(key).resolve()
        blocked = FeatureStatus(False, "missing lithium")
        state = RuntimeState(
            {"takt": "1"}, {key: blocked, "mixin.rays": FeatureStatus(True, "default")}
        )
        with self.assertRaisesRegex(ValueError, key):
            state.validate(variant, [], [])
        with self.assertRaisesRegex(ValueError, key):
            state.validate(variant, [], [], {key: FeatureStatus(False, "config")})
        state.validate(variant, [], ["lithium"], {key: blocked})

    def test_incomplete_or_inconsistent_responses_fail(self) -> None:
        with self.assertRaisesRegex(ValueError, "loaded mods"):
            loaded_mods(MODS.replace("4 mods", "5 mods"))
        for lines in (
            (HEADER, ON),
            (HEADER, ON, ON),
            (HEADER, ON, "mixin.rays=on (default)"),
        ):
            server = Mock(spec=Server, console=Replay(*lines))
            with (
                self.subTest(lines=lines),
                self.assertRaises((ValueError, RuntimeError)),
            ):
                RuntimeState.capture(server, self.variant)

    def test_fabric_counts_shared_nested_modules_once(self) -> None:
        nested = MODS.splitlines()[2]
        shared = MODS.replace("    - takt", nested + "\n    - takt")
        self.assertEqual(loaded_mods(shared), loaded_mods(MODS))
        with self.assertRaisesRegex(ValueError, "Conflicting"):
            loaded_mods(shared.replace("6.4.6", "6.4.7", 1))

    def test_command_queries_ignore_previous_output(self) -> None:
        server = Mock(spec=Server, console=Replay(OFF))
        self.assertEqual(
            Takt(server).status("mixin.rays"), FeatureStatus(False, "config")
        )
        server.console = Replay("No pending changes")
        self.assertEqual(Takt(server).check_config(), "No pending changes")
