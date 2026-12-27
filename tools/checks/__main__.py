"""Run the repository checks and the Gradle build"""

import os
import subprocess

import pytest

from .repository import ROOT, run_repository_checks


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
    return result.returncode


if __name__ == "__main__":
    raise SystemExit(main())
