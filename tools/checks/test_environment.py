"""Exercise Fabric mod selection without starting a server"""

from io import BytesIO
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from tools.environment import Environment, ModSelection
from tools.server.config import LOCAL
from tools.server.mods import installed_mods


class InventoryTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.mods = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))

    def test_only_top_level_fabric_ids_are_selectable(self) -> None:
        nested = BytesIO()
        with ZipFile(nested, "w") as archive:
            archive.writestr("fabric.mod.json", '{"id":"fabric-networking-api-v1"}')
        outer = self.mods / "unrelated-name.jar"
        with ZipFile(outer, "w") as archive:
            archive.writestr(
                "fabric.mod.json",
                '{"id":"fabric-api","jars":[{"file":"META-INF/jars/network.jar"}]}',
            )
            archive.writestr("META-INF/jars/network.jar", nested.getvalue())
        with ZipFile(self.mods / "library.jar", "w") as archive:
            archive.writestr("readme", "No Fabric metadata")
        inventory = installed_mods(self.mods)
        self.assertEqual(inventory, {"fabric-api": outer})
        with self.assertRaisesRegex(ValueError, "fabric-networking-api-v1"):
            ModSelection.minimal("fabric-networking-api-v1").resolve(inventory)

    def test_duplicate_ids_fail_before_filtering(self) -> None:
        for name in ("first.jar", "second.jar"):
            with ZipFile(self.mods / name, "w") as archive:
                archive.writestr("fabric.mod.json", '{"id":"spark"}')
        with self.assertRaisesRegex(ValueError, "Duplicate mod spark"):
            installed_mods(self.mods, omit=("spark",))


class SelectionTests(unittest.TestCase):
    def test_defaults_and_explicit_selection(self) -> None:
        inventory = {
            "spark": Path("spark.jar"),
            "takt": Path("build.jar"),
            "takt_test": Path("test.jar"),
            "takt_benchmark_probe": Path("probe.jar"),
            "carpet": Path("players.jar"),
        }
        minimal = ModSelection.minimal()
        self.assertEqual(
            minimal.with_mods("carpet").resolve(inventory),
            {"carpet": Path("players.jar")},
        )
        self.assertEqual(minimal.resolve(inventory), {})
        pack = ModSelection.pack()
        selected = pack.without("spark", "vmp").resolve(inventory)
        self.assertEqual(list(selected), ["carpet"])
        self.assertEqual(list(pack.resolve(inventory)), ["carpet", "spark"])

    def test_invalid_requests(self) -> None:
        for base in (ModSelection.minimal(), ModSelection.pack()):
            with self.assertRaisesRegex(ValueError, "lithium, vmp"):
                base.with_mods("vmp", "lithium").resolve({})
            with self.assertRaisesRegex(ValueError, "carpet"):
                base.without("carpet").with_mods("carpet")
            for role in ("takt", "takt_test", "takt_benchmark_probe"):
                with self.assertRaisesRegex(ValueError, role):
                    base.with_mods(role)
                with self.assertRaisesRegex(ValueError, role):
                    base.without(role)

    def test_check_only_selected_jar_names_case_insensitively(self) -> None:
        inventory = {"vmp": Path("a/Mod.jar"), "lithium": Path("b/mod.jar")}
        with self.assertRaisesRegex(ValueError, "collision"):
            ModSelection.pack().resolve(inventory)
        self.assertEqual(
            ModSelection.minimal("vmp").resolve(inventory), {"vmp": inventory["vmp"]}
        )

    def test_matrix_overrides_only_the_two_integrations(self) -> None:
        inventory = {
            mod: Path(f"{mod}.jar") for mod in ("carpet", "spark", "lithium", "vmp")
        }
        for base in (ModSelection.minimal(), ModSelection.pack()):
            mods = base.with_mods("carpet", "vmp").without("spark", "lithium")
            original = Environment("test", mods)
            self.assertEqual(
                [
                    (env.name, list(env.mods.resolve(inventory)))
                    for env in original.matrix()
                ],
                [
                    ("neither", ["carpet"]),
                    ("lithium", ["carpet", "lithium"]),
                    ("vmp", ["carpet", "vmp"]),
                    ("lithium-vmp", ["carpet", "lithium", "vmp"]),
                ],
            )
            self.assertEqual(list(original.mods.resolve(inventory)), ["carpet", "vmp"])
