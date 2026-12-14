# Develop Takt

Parent: [Documentation index](README.md)

## Contents

- [Develop Takt](#develop-takt)
  - [Contents](#contents)
  - [Run the project checks](#run-the-project-checks)
  - [Run GameTests](#run-gametests)
  - [Run a local server smoke test](#run-a-local-server-smoke-test)
  - [Compare builds under load](#compare-builds-under-load)
  - [Run the stress ground](#run-the-stress-ground)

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

The honey sorter test sends a dropped stack around a bend, checks that it overlaps the locked hopper's column along the honey edge and verifies that the next intended hopper collects the full stack. The water and hopper ticks use Vanilla behavior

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

The probe writes Vanilla tick durations and their start timestamps to CSV. It records allocations and CPU time for the server thread and the whole JVM between tick boundaries. Heap used at the end of the run includes objects still waiting for collection. Use the JFR report for after-GC heap, pause durations and how many ticks at or above the p99 rank overlap a GC pause. A pause can overlap a slow tick without accounting for its full duration

```sh
python scripts/benchmark_report.py /bench/mixed-run --jfr-tool /jdk-25/bin/jfr
```

Use `--workload worldgen` with Chunky installed for fresh chunk generation. Set the dimension, center and radius outside the prepared mixed-workload area and give the run its own output directory. Worldgen reports elapsed time and processed chunks separately from the mixed workload

## Run the stress ground

Use the same sealed fixture for these cases. The runner builds the arena above prepared Overworld chunks and starts the entities in each run's own copy. Only the bridge scenarios need a Carpet player to hold wheat and lure the cows

| Scenario | What runs |
| --- | --- |
| `fire` | 240 burning sheep with regeneration so they keep taking damage through the sample |
| `flock` | 320 ticking chickens in a fenced pen |
| `drops` | 2,304 spaced netherrack item entities resting on the ground |
| `moving-drops` | 2,304 block items in 288 flowing-water channels over packed ice, with a dry ice runout |
| `bridge` | 12 cows following wheat back and forth over a one-block-wide crossing |
| `bridge-drops` | The same crossing with items on it and a separate field of dropped items below |
| `combined` | The fire pen, flock, settled item field and item-covered crossing together. This is the default stress scenario |
| `hopper-transfer` | 64 active hoppers moving blocks from filled barrels into empty ones |
| `hopper-idle` | The same 64 hoppers and inventory contents with the hoppers locked |
| `item-merging` | Repeated waves of single-item drops that can merge inside 36 separate cells |

```sh
python scripts/server_benchmark.py --java /jdk-25/bin/java --cpus 0,2,4 run \
  --fixture /bench/fixture --output /bench/item-stress \
  --probe build/libs/takt-benchmark-probe.jar \
  --workload stress --scenario moving-drops \
  --variant A=/bench/control.jar --variant B=/bench/candidate.jar \
  --warmup 1200 --ticks 2400 --repeats 3 --jfr
```

The report compares the populations at the start and end of the measured ticks and counts crossings, hopper transfers and merges during that interval. It also shows how many distinct cows have ever crossed. The fixed drop populations use Vanilla's special pickup delay to disable pickup and merging. Use `item-merging` to exercise normal stack merging

The water channels return drops to their own lane after they reach the dry runout. The report includes those passes, the number of moving items and any change in units or entities. Recycling uses commands whose work is included in the sample

The placements are fixed. AI, falls and item movement can still vary, so check the observed work before interpreting a timing difference. Keep warm-up and measurement together at or below 5,400 ticks so the dropped items and the timed fire setup stay active
