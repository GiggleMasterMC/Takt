# Takt benchmarks

[Project README](../../README.md)

- [Server performance mods](server-mods.md) covers the test plan for Takt at 20 TPS and uncapped, with and without
  Lithium, C2ME, FerriteCore, ModernFix and VMP
- [Full modpack](full-pack.md) compares Takt on and off with five Carpet players and two warm-up lengths
- [Piglin Donjon](piglin-donjon.md) compares the structure index with linear search under sustained spawn checks
- [Mod versions](mod-versions.md) lists tested builds and overlapping patches
- [Experiments](../README.md#experiments) covers individual patches and prototypes

## Compare builds under load

Start with the [existing traces](../../CONTRIBUTING.md#investigate-slower-ticks). For a specific open question,
use a short profile with the relevant workload. Once you have a candidate, follow the
[comparison rules](../../CONTRIBUTING.md#before-opening-a-pr). With two variants, `--repeats 2` runs
A/B then B/A. Keep the four runs and their traces

Start with a local [Fabric server](../server.md#install) with Carpet. Use separate directories for the source,
fixture and output. The runner creates a fresh world and caps the heap at 8 GiB. Pick three CPU indexes on separate
physical cores

```sh
./gradlew benchmarkProbeJar
python scripts/server_benchmark.py --java /jdk/bin/java --cpus 0,2,4 prepare \
  --source /bench/source --fixture /bench/fixture
python scripts/server_benchmark.py --java /jdk/bin/java --cpus 0,2,4 run \
  --fixture /bench/fixture --output /bench/mixed-run \
  --probe build/libs/takt-benchmark-probe.jar \
  --variant A=/bench/control.jar --variant B=/bench/candidate.jar \
  --warmup 7200 --ticks 2400 --repeats 2 --jfr
```

To compare the pack with and without Takt, copy the JAR to `/bench/takt.jar` and replace both `--variant` arguments
with `--without-takt --variant takt=/bench/takt.jar`. The runner starts `control` with the probe and no Takt JAR.

Mixed and stress workloads target 20 TPS by default. Compare p99 and the longest tick against the 50 ms budget.
Add `--sprint` to measure uncapped TPS. Background workers get less wall time between ticks. Use a new output
directory for each mode

Set per-variant switches with `--variant-config takt=/bench/takt.properties`. For the performance baseline, set
`rule.netherfarm=false` and leave the default patches enabled. Each run starts from the same verified world and mod
files. The fixture manifest records each JAR's SHA-256 and the world hash. Keep it with the results.
Compare waypoint arrivals, kills, harvests and placements before comparing tick times. If the source server has
Spark, add `--spark` for a local profile

The probe records tick durations, start times, allocations and CPU time. The report calculates 479 intervals
from 480 measured ticks. Each interval runs from one tick start to the next and includes time spent waiting.
The report shows p50, p95, p99, the longest interval with its tick numbers and the first tick's duration,
and the count of intervals at least 100 ms long. At 20 TPS that covers two tick periods

For runs with `--jfr`, compare heap after GC and pause duration. Check how many ticks at or above p99 overlap
a GC pause

```sh
python scripts/benchmark_report.py /bench/mixed-run --jfr-tool /jdk/bin/jfr
```

For fresh chunk generation, install Chunky and use `--workload worldgen`. Pick a dimension, center and radius outside
the mixed workload area and a separate output directory. Worldgen reports elapsed time and processed chunks separately

## Run a stress scenario

The stress runner supports 7,200 warm-up ticks and 2,400 measured ticks. It checks populations and item counts at
setup, after warm-up and at the end. Use shorter runs to check a new setup

Use the same verified fixture. The runner builds each arena in a fresh copy. TNT runs in the Nether. The other
scenarios use the Overworld. Only the bridge scenarios need a Carpet player to lure cows with wheat

- `fire` - 240 burning sheep with regeneration so they keep taking damage through the sample
- `flock` - 320 ticking chickens in a fenced pen
- `drops` - 2,304 spaced netherrack item entities resting on the ground
- `moving-drops` - 2,304 block items in 288 flowing-water channels over packed ice, with a dry ice runout
- `bridge` - 12 cows following wheat back and forth over a one-block-wide crossing
- `bridge-drops` - The same crossing with items on it and a separate field of dropped items below
- `combined` - The fire pen, flock, settled item field and item-covered crossing together. This is the default stress
  scenario
- `hopper-transfer` - 64 active hoppers moving blocks from filled barrels into empty ones
- `hopper-idle` - The same 64 hoppers and inventory contents with the hoppers locked
- `item-merging` - Repeated waves of single-item drops that can merge inside 36 separate cells
- `tnt` - [Piston pushes, block drops and a pair of 10,000 TNT bursts](#tnt-in-the-nether)

```sh
python scripts/server_benchmark.py --java /jdk/bin/java --cpus 0,2,4 run \
  --fixture /bench/fixture --output /bench/item-stress \
  --probe build/libs/takt-benchmark-probe.jar \
  --workload stress --scenario moving-drops \
  --variant A=/bench/takt.jar --variant B=/bench/takt.jar \
  --variant-config A=/bench/queue-off.properties --variant-config B=/bench/queue-on.properties \
  --warmup 7200 --ticks 2400 --repeats 2 --sprint --jfr --movement-queue
```

The report compares populations before and after the sample. It counts crossings, distinct cows that crossed, hopper
transfers and merges. Fixed drop populations use Vanilla’s special pickup delay to block pickup and merging. Use
`item-merging` for normal stack merging

Each water channel returns drops to the same lane after the dry runout. The report counts passes, moving items and
changes in item units or entity counts. Recycling commands run inside the sample

For `moving-drops` with `--sprint`, the runner freezes the world before spawning items. Each sprint advances
the world for its requested ticks plus one transition tick before the freeze resumes. The runner checks the
elapsed game time at all three boundaries and rejects a return on either transition tick. Use warm-up and
measurement lengths divisible by five. Compare `flow_recycled` across variants before interpreting throughput

Keep the combined duration within 9,600 ticks. Fixed drops use unlimited lifetime. Merge waves start at age -6,000
so the items can still merge. Each hopper starts with 24 stacks in its supply barrel. Fire and regeneration last
12,000 ticks

## TNT in the Nether

Use the benchmark probe and a disposable copy with a Nether that reaches Y 223. The setup replaces blocks around
(648, 208, 8). Each 20-tick wave pushes 12 TNT with a piston. A separate charge breaks Netherrack outside the
stack so the test can count drops before cleanup. The runner checks the push, drop and explosion counts in both
intervals. Use multiples of 20 for both tick counts

```sh
python scripts/server_benchmark.py --java /jdk/bin/java --cpus 0,2,4 run \
  --fixture /bench/fixture --output /bench/tnt --probe build/libs/takt-benchmark-probe.jar \
  --workload stress --scenario tnt --variant A=/bench/reference.jar --variant B=/bench/candidate.jar \
  --variant-config A=/bench/reference.properties --variant-config B=/bench/candidate.properties \
  --warmup 7200 --ticks 2400 --repeats 2 --sprint
```

The probe seeds each explosion by its index within the tick. After the waves, the runner disables drops and fires
10,000 TNT at 49 positions above obsidian with four glass blocks and three iron golems. It repeats the same setup
in the same JVM. Each burst must finish in one tick. Read `first-ticks.csv` and `repeat-ticks.csv` for the two
durations, and the matching `*-metrics.json` files for CPU and allocation. The normal report covers only the waves

## Trace movement queues

For the example above, put `mixin.entitymovement=false` in A and `mixin.entitymovement=true` in B. Keep the remaining
settings identical. Run both orders again without `--movement-queue` when comparing throughput

The optional probe reads the actual backing array length after each movement on Java 25. It tracks capacity across
clears and records additions, peak queue size and growths per server tick. The first addition establishes the initial
capacity. The runner opens `java.util` only for this trace

Read `taktbench-warmup-ticks.csv` and `taktbench-ticks.csv` separately. The report counts growths on ticks at or above
p99 in each window. With `--jfr`, check which slow measurement ticks also overlap a GC pause. Inspect those ticks
and the preceding work before attributing a spike to queue growth
