# Develop Takt

Parent: [Documentation index](README.md)

## Contents

- [Develop Takt](#develop-takt)
  - [Contents](#contents)
  - [Run the project checks](#run-the-project-checks)
  - [Run GameTests](#run-gametests)
  - [Run a local server smoke test](#run-a-local-server-smoke-test)
  - [Compare builds under load](#compare-builds-under-load)

## Run the project checks

Start with a Git checkout, JDK 25 and Python 3.11 or newer. The Gradle wrapper and Fabric Loom fetch the build dependencies. CI runs the same check on Linux and Windows

```sh
python scripts/check.py
```

The script checks file encoding, final newlines, Git whitespace and local links. It also checks that you can get to every Markdown page from the root README. Gradle builds Takt and both test probes and runs Spotless. Takt uses the Android variant of Google Java Style with four spaces

```sh
./gradlew spotlessApply
```

Use `./gradlew.bat` in PowerShell or Command Prompt. You'll get `build/libs/takt-<version>.jar` and `build/libs/takt-test-probe.jar`

## Run GameTests

Run the server GameTests on their own when you're working on a patch. They're also part of `build`

```sh
./gradlew runGameTest
```

Use GameTests to check that the patch preserves behavior. For speed or memory claims, run the same workload with and without the patch and record what changes

## Run a local server smoke test

Set up a throwaway Minecraft 26.3 Fabric server on `127.0.0.1` with `server-port=0` and a compatible Carpet JAR. Put both Takt JARs in its `mods` folder. The script expects the server launcher to be named `fabric-server-launcher.jar`

```sh
python src/test/server_smoke.py /path/to/test-server --registration
python src/test/server_smoke.py /path/to/test-server --staggered
```

`--registration` checks feature loading without Spark. To test Spark too, install Spark and its Fabric API dependencies in the fixture and pass `--with-spark`

To check Vanilla saves, set `mixin.autosave=false`. Run registration with `--without-autosave` and the save test with `--vanilla-periodic` in place of `--staggered`

## Compare builds under load

Use a local Minecraft 26.3 Fabric server installation with Carpet as the source. Keep working directories separate from the source and from each other. The runner creates a new fixture world and uses three CPU indexes on separate physical cores with a fixed 8 GiB maximum heap. Use CPU indexes that match your machine

```sh
./gradlew benchmarkProbeJar
python scripts/server_benchmark.py --java /jdk-25/bin/java --cpus 0,2,4 prepare \
  --source /bench/source --fixture /bench/fixture
python scripts/server_benchmark.py --java /jdk-25/bin/java --cpus 0,2,4 run \
  --fixture /bench/fixture --output /bench/mixed-run \
  --probe build/libs/takt-benchmark-probe.jar \
  --variant A=/bench/control.jar --variant B=/bench/candidate.jar \
  --warmup 1200 --ticks 2400 --repeats 3 --jfr
```

Use `--variant-config A=/bench/control.properties` to set feature switches per variant. Each run starts from the same verified world and mod files. The mixed workload counts arrivals at waypoints, kills, harvests and placements. Compare the recorded action counts before interpreting the tick timings. Spark can also write a local profile with `--spark` if it is in the source installation

The probe writes Vanilla tick durations to CSV and records server-thread allocations, process allocations and CPU time between tick boundaries. Heap used at the end of the run includes objects still waiting for collection. Read the after-GC heap and pause durations from the JFR capture when a collection occurs during the measurement

```sh
python scripts/benchmark_report.py /bench/mixed-run --jfr-tool /jdk-25/bin/jfr
```

Use `--workload worldgen` with Chunky installed for fresh chunk generation. Set the dimension, center and radius outside the prepared mixed-workload area and give the run its own output directory. Worldgen reports elapsed time and processed chunks separately from the mixed workload
