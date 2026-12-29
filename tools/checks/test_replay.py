"""Exercise replay selection and rejection of incomplete results without starting a JVM"""

from contextlib import redirect_stdout
import json
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZipFile

from tools.analysis.parity import EXPECTED
from tools.benchmark import replay
from tools.benchmark.inputs import write_json
from tools.environment import ModSelection
from tools.matrix import Matrix, environments
from tools.server.config import LOCAL


class ReplayTests(unittest.TestCase):
    def setUp(self) -> None:
        LOCAL.mkdir(exist_ok=True)
        self.root = Path(self.enterContext(TemporaryDirectory(dir=LOCAL)))
        inventory = {
            name: self.root / f"{name}.jar"
            for name in ("fabric-api", "carpet", "vmp", "lithium")
        }
        self.matrix = Matrix(self.root, inventory)
        self.probe = self.root / "probe.jar"
        with ZipFile(self.probe, "w") as archive:
            archive.writestr("fabric.mod.json", '{"id":"takt_benchmark_probe"}')
            archive.writestr(
                "taktbench-probes.json",
                json.dumps({"samples": [], "replays": list(EXPECTED)}),
            )
        self.enterContext(patch.object(replay, "BOXES", self.root / "donjon-boxes.csv"))
        replay.BOXES.touch()
        self.base = ModSelection.minimal("fabric-api", "carpet")

    def jobs(
        self, name: str, mods: ModSelection, matrix: bool = False
    ) -> list[replay.Job]:
        choices = tuple(
            self.matrix.resolve(env, probe=self.probe)
            for env in environments(mods, matrix)
        )
        return replay.plan(name, self.matrix, choices)

    def test_only_tracking_adds_vmp(self) -> None:
        jobs = self.jobs("all", self.base)
        self.assertEqual({job.name for job in jobs}, set(EXPECTED))
        for job in jobs:
            self.assertEqual("vmp" in job.mods.required, job.name == "tracking")
        with self.assertRaisesRegex(ValueError, "vmp"):
            self.jobs("tracking", self.base.without("vmp"))
        with self.assertRaisesRegex(ValueError, "Carpet"):
            self.jobs("save-phase", ModSelection.pack().without("carpet"))

    def test_matrix_requires_vmp_only_for_tracking(self) -> None:
        jobs = self.jobs("all", self.base, True)
        self.assertEqual(
            [job.path.as_posix() for job in jobs if job.name == "tracking"],
            ["vmp/tracking", "lithium-vmp/tracking"],
        )
        self.assertEqual(len(jobs), 4 * len(EXPECTED) - 2)

    def test_missing_donjon_input_does_not_block_other_jobs(self) -> None:
        replay.BOXES.unlink()
        self.assertEqual(len(self.jobs("path", self.base)), 1)
        with self.assertRaisesRegex(FileNotFoundError, "piece boxes"):
            self.jobs("all", self.base)

    def test_carpet_rays_require_carpet_but_not_lithium(self) -> None:
        self.assertEqual(len(self.jobs("tnt-carpet", self.base)), 1)
        with self.assertRaisesRegex(ValueError, "Carpet"):
            self.jobs("tnt-carpet", ModSelection.minimal("fabric-api"))

    def test_carpet_rays_reject_matching_broken_replays(self) -> None:
        result = {key: value or 0 for key, value in EXPECTED["tnt-carpet"].items()}
        result.update(blocks=20, packetBlocks=10)
        for key, value in (
            ("calls", 3),
            ("packets", 0),
            ("packetBlocks", 7),
            ("fixedFar", 1),
        ):
            with self.subTest(key=key), self.assertRaises(ValueError):
                write_json(self.root / "taktbench-replay.json", result | {key: value})
                replay.compare_replay("tnt-carpet", self.root, self.root)

    def test_report_rechecks_both_sides_and_diagnostics(self) -> None:
        write_json(self.root / "replays.json", {"jobs": {"minimal/save-phase": {}}})
        path = self.root / "minimal/save-phase"
        for variant in ("A", "B"):
            target = path / variant
            target.mkdir(parents=True)
            write_json(target / "taktbench-replay.json", EXPECTED["save-phase"])
            (target / "taktbench-save-phases.csv").write_text(
                "slots\n1\n2\n3\n4\n", encoding="utf-8"
            )
        with redirect_stdout(StringIO()):
            replay.report(self.root)
        with self.assertRaisesRegex(ValueError, "diagnostic rows"):
            (path / "B/taktbench-save-phases.csv").write_text(
                "slots\n", encoding="utf-8"
            )
            replay.report(self.root)

    def test_reject_equally_invalid_counts(self) -> None:
        for value in (True, 4.0, 0):
            with self.subTest(value=value), self.assertRaisesRegex(ValueError, "saves"):
                write_json(
                    self.root / "taktbench-replay.json",
                    {"checkedSlots": 205, "saves": value},
                )
                replay.compare_replay("save-phase", self.root, self.root)
