"""Run the repository checks and the Gradle build"""

import os
import subprocess
from pathlib import Path

from repository_checks import run_repository_checks


def main() -> int:
    root = Path(__file__).resolve().parents[1]
    run_repository_checks(root)
    wrapper = root / ("gradlew.bat" if os.name == "nt" else "gradlew")
    result = subprocess.run(
        (str(wrapper), "build", "testProbeJar", "benchmarkProbeJar", "--console=plain"),
        cwd=root,
        check=False,
    )
    return result.returncode


if __name__ == "__main__":
    raise SystemExit(main())
