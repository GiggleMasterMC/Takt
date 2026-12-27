"""Exercise Gradle discovery in a disposable project without touching local runs"""

import json
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from .repository import ROOT

PACKAGE = "io.github.smolblackhole.takt"
GENERATE = ("processResources", "processGametestResources", "generateFeatureDocs")


class GradleTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        local = ROOT / ".local"
        local.mkdir(exist_ok=True)
        project = TemporaryDirectory(prefix="takt-build-", dir=local)
        cls.root = Path(cls.enterClassContext(project))
        for name in ("gradle", "src"):
            shutil.copytree(ROOT / name, cls.root / name)
        for name in (
            "build.gradle",
            "settings.gradle",
            "gradle.properties",
            "gradlew",
            "gradlew.bat",
        ):
            shutil.copy2(ROOT / name, cls.root)
        (cls.root / "docs").mkdir()
        shutil.copy2(ROOT / "docs/features.md", cls.root / "docs")

    root: Path

    def gradle(self, *args: str, error: str | None = None) -> str:
        wrapper = self.root / ("gradlew.bat" if os.name == "nt" else "gradlew")
        result = subprocess.run(
            [wrapper, "--offline", "--no-build-cache", "--console=plain", *args],
            cwd=self.root,
            capture_output=True,
            text=True,
            errors="replace",
            timeout=180,
        )
        output = result.stdout + result.stderr
        if error is None:
            self.assertEqual(result.returncode, 0, output)
        else:
            self.assertNotEqual(result.returncode, 0, output)
            self.assertIn(error, output)
        return output

    def snapshot(self) -> dict[str, bytes]:
        build = self.root / "build"
        return {
            path.relative_to(build).as_posix(): path.read_bytes()
            for name in (
                "generated/takt-registration",
                "generated/takt-gametests",
                "generated/feature-docs",
                "resources/main",
                "resources/gametest",
            )
            for path in (build / name).rglob("*")
            if path.is_file()
        }

    def test_gametest_mods(self) -> None:
        for flags, lithium, vmp in (
            ((), False, False),
            (("-PwithLithium", "-PwithVmp=false"), True, False),
            (("-PwithLithium=false", "-PwithVmp"), False, True),
            (("-PwithLithium=true", "-PwithVmp=true"), True, True),
        ):
            with self.subTest(flags=flags):
                tree = self.gradle(
                    "dependencies",
                    "--configuration",
                    "gametestRuntimeClasspath",
                    *flags,
                )
                self.assertNotIn(" FAILED", tree)
                self.assertEqual("maven.modrinth:lithium:" in tree, lithium)
                self.assertEqual("maven.modrinth:vmp-fabric:" in tree, vmp)

        for flag in ("withLithium", "withVmp", "testOptIns"):
            self.gradle("gametestClasses", f"-P{flag}=invalid", error=flag)

    def test_invalid_vmp(self) -> None:
        self.gradle(
            "gametestClasses", "-PwithVmp", "-PvmpJar=other.jar", error="either"
        )
        self.gradle("gametestClasses", "-PvmpJar=missing.jar", error="vmpJar")
        with ZipFile(self.root / "other.jar", "w") as archive:
            archive.writestr("fabric.mod.json", '{"id": "other"}')
        self.gradle("gametestClasses", "-PvmpJar=other.jar", error="vmpJar")

    def test_probe_jars(self) -> None:
        benchmark = self.gradle("benchmarkProbeJar")
        self.assertIn(":compileBenchmarkJava", benchmark)
        self.assertNotIn(":compileTestProbeJava", benchmark)
        self.assertNotIn(":compileJava", benchmark)
        self.gradle("jar", "testProbeJar")

        jars: dict[str, set[str]] = {}
        for path in (self.root / "build/libs").glob("*.jar"):
            with ZipFile(path) as archive:
                entries = archive.namelist()
                self.assertEqual(entries.count("fabric.mod.json"), 1)
                metadata = json.loads(archive.read("fabric.mod.json"))
                identifier = metadata["id"]
                self.assertNotIn(identifier, jars)
                jars[identifier] = set(entries)
                if identifier == "takt_benchmark_probe":
                    self.assertNotIn("takt", metadata["depends"])
                    self.assertIn("taktbench/GeneratedProbes.class", entries)
                    self.assertEqual(metadata["mixins"], ["takt-benchmark.mixins.json"])
                    config = json.loads(archive.read(metadata["mixins"][0]))
                    registry = json.loads(archive.read("taktbench-probes.json"))
                    self.assertEqual(config["plugin"], "taktbench.ReplayMixins")
                    self.assertIn(
                        config["plugin"].replace(".", "/") + ".class", entries
                    )
                    hooks = [
                        config["package"] + "." + name for name in config["mixins"]
                    ]
                    self.assertEqual(hooks, sorted(registry["mixins"]))
                    for hook in hooks:
                        self.assertIn(hook.replace(".", "/") + ".class", entries)

        self.assertEqual(set(jars), {"takt", "takt_test", "takt_benchmark_probe"})
        self.assertIn("takt-features.json", jars["takt"])
        self.assertIn("taktprobe/StatusProbe.class", jars["takt_test"])
        self.assertIn("taktbench/TickBench.class", jars["takt_benchmark_probe"])
        for identifier, files in jars.items():
            with self.subTest(mod=identifier):
                self.assertEqual(
                    any(f.startswith(("verification/", "taktprobe/")) for f in files),
                    identifier == "takt_test",
                )
                self.assertEqual(
                    any(f.startswith("taktbench/") for f in files),
                    identifier == "takt_benchmark_probe",
                )
                self.assertEqual(
                    "takt-test.mixins.json" in files, identifier == "takt_test"
                )
                self.assertEqual(
                    "takt-benchmark.mixins.json" in files,
                    identifier == "takt_benchmark_probe",
                )
                self.assertFalse(any(f.startswith("benchmark-probe/") for f in files))

    def test_incremental_probes(self) -> None:
        task = "generateBenchmarkProbes"
        output = self.root / "build/generated/takt-probes"

        def snapshot() -> dict[str, bytes]:
            return {
                path.relative_to(output).as_posix(): path.read_bytes()
                for path in output.rglob("*")
                if path.is_file()
            }

        self.gradle("clean", task)
        baseline = snapshot()
        self.assertIn(f":{task} UP-TO-DATE", self.gradle(task))
        package = self.root / "src/benchmark/java/taktbench"
        probe = package / "DiscoveryProbe.java"
        hook = package / "mixin/DiscoveryMixin.java"
        declaration = """package taktbench;
// @Probe("ignored")
@Probe("discovery-test")
public class DiscoveryProbe implements SampleProbe {
    public void start(int ticks) {}
    public void stop() {}
}
"""
        probe.write_text(declaration, encoding="utf-8")
        hook.write_text(
            """package taktbench.mixin;
@org.spongepowered.asm.mixin.Mixin(Object.class)
@taktbench.ProbeMixin({"discovery-test", "pistons"})
class DiscoveryMixin {}
""",
            encoding="utf-8",
        )
        self.gradle(task)
        added = snapshot()
        registry = json.loads(added["resources/taktbench-probes.json"])
        self.assertIn("discovery-test", registry["samples"])
        self.assertNotIn("ignored", registry["samples"])
        self.assertIn("pistons", registry["replays"])
        self.assertEqual(
            registry["mixins"]["taktbench.mixin.DiscoveryMixin"],
            ["discovery-test", "pistons"],
        )
        self.assertIn(
            b'case "discovery-test" -> new taktbench.DiscoveryProbe();',
            added["java/taktbench/GeneratedProbes.java"],
        )
        self.gradle("clean", task)
        self.assertEqual(snapshot(), added)

        probe.write_text(
            declaration.replace("discovery-test", "pistons"), encoding="utf-8"
        )
        self.gradle(task, error="Duplicate probe ID pistons")
        probe.unlink()
        self.gradle(task, error="Unknown probe ID discovery-test")
        hook.unlink()
        self.gradle(task)
        self.assertEqual(snapshot(), baseline)

    def test_feature_docs(self) -> None:
        page = self.root / "docs/features.md"
        original = page.read_bytes()
        page.write_text("stale", encoding="utf-8")
        self.gradle("checkFeatureDocs", error="docs/features.md is out of date")
        self.gradle("updateFeatureDocs", "checkFeatureDocs")
        self.assertEqual(page.read_bytes(), original.replace(b"\r\n", b"\n"))

    def test_incremental_registration(self) -> None:
        self.gradle("clean", *GENERATE, "checkFeatureDocs")
        baseline = self.snapshot()
        unchanged = self.gradle(*GENERATE)
        for task in (
            "generateTaktRegistration",
            "generateGameTestRegistration",
            "generateFeatureDocs",
        ):
            self.assertIn(f":{task} UP-TO-DATE", unchanged)
        self.assertEqual(self.snapshot(), baseline)
        main = self.root / "src/main/java" / PACKAGE.replace(".", "/")
        feature = main / "features/discoverytest"
        mixins = feature / "mixins"
        mixins.mkdir(parents=True)
        declaration = feature / "package-info.java"
        mixin = mixins / "ProbeMixin.java"
        test = self.root / "src/gametest/java/ProbeTests.java"
        probes = test.parent / PACKAGE.replace(".", "/") / "gametest/mixins"
        observer = probes / "DiscoveryProbe.java"
        observer.write_text(
            f"package {PACKAGE}.gametest.mixins;\n"
            "@org.spongepowered.asm.mixin.Mixin(Object.class) class DiscoveryProbe {}\n",
            encoding="utf-8",
        )
        declaration.write_text(
            f'@{PACKAGE}.config.MixinOption(description = "Probe")\npackage {PACKAGE}.features.discoverytest;\n',
            encoding="utf-8",
        )
        mixin.write_text(
            f"package {PACKAGE}.features.discoverytest.mixins;\n"
            "@org.spongepowered.asm.mixin.Mixin(Object.class) class ProbeMixin {}\n",
            encoding="utf-8",
        )
        test.write_text(
            f"""package probe;
import {PACKAGE}.api.TaktExtension;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

public class ProbeTests implements TaktExtension {{
    public void register(Registration registration) {{}}
    @GameTest public void first(GameTestHelper helper) {{}}
    @GameTest public void second(GameTestHelper helper) {{}}
}}
""",
            encoding="utf-8",
        )
        self.gradle(*GENERATE)
        added = self.snapshot()
        self.assertIn("resources/main/takt.mixin.discoverytest.mixins.json", added)
        self.assertIn(
            b"mixin.discoverytest` (On by default)",
            added["generated/feature-docs/features.md"],
        )
        entries = json.loads(added["resources/gametest/fabric.mod.json"])["entrypoints"]
        self.assertEqual(entries["fabric-gametest"].count("probe.ProbeTests"), 1)
        probes_json = json.loads(added["resources/gametest/takt-gametest.mixins.json"])
        self.assertEqual(probes_json["mixins"].count("DiscoveryProbe"), 1)
        self.assertNotIn("resources/main/takt-gametest.mixins.json", added)
        with self.subTest("test extension"):
            self.assertEqual(entries["takt:extension"].count("probe.ProbeTests"), 1)

        option = main / "config/MixinOption.java"
        original = option.read_text(encoding="utf-8")
        option.write_text(
            original.replace("default true", "default false"), encoding="utf-8"
        )
        self.gradle(*GENERATE)
        changed = self.snapshot()
        with self.subTest("annotation default"):
            self.assertIn(
                b"mixin.discoverytest` (Off by default)",
                changed["generated/feature-docs/features.md"],
            )
        self.gradle("clean", *GENERATE)
        self.assertEqual(self.snapshot(), changed)

        option.write_text(original, encoding="utf-8")
        for path in (test, observer, mixin, declaration):
            path.unlink()
        self.gradle(*GENERATE, "checkFeatureDocs")
        self.assertEqual(self.snapshot(), baseline)


if __name__ == "__main__":
    unittest.main()
