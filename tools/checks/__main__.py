"""Run the repository checks and the Gradle build"""

import os
import subprocess

import pytest

from tools.analysis.parity import EXPECTED
from tools.benchmark.discovery import catalog
from tools.benchmark.probes import check_probes
from tools.matrix import LIBS
from tools.variant import Variant, discover_features

from .repository import ROOT, run_repository_checks


def check_scenario_ids() -> None:
    build = Variant.current().build
    assert build is not None
    features = discover_features(build)
    samples = {"movement-queue"}
    for name, definition in catalog().items():
        if definition.feature is not None and definition.feature not in features:
            raise ValueError(f"{name}: unknown Takt feature {definition.feature}")
        samples.update(definition.probes)
    check_probes(
        LIBS / "takt-benchmark-probe.jar", tuple(sorted(samples)), tuple(EXPECTED)
    )


def main() -> int:
    run_repository_checks(ROOT)
    status = pytest.main(["-q", str(ROOT / "tools/checks")])
    if status:
        return int(status)
    wrapper = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    result = subprocess.run(
        (str(wrapper), "build", "testProbeJar", "benchmarkProbeJar", "--console=plain"),
        cwd=ROOT,
        check=False,
    )
    if result.returncode == 0:
        check_scenario_ids()
    return result.returncode


if __name__ == "__main__":
    raise SystemExit(main())
