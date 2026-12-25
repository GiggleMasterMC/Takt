# Takt benchmarks

[Project README](../../README.md)

- [Server performance mods](server-mods.md) covers the test plan for Takt at 20 TPS and uncapped, with and without
  Lithium, C2ME, FerriteCore, ModernFix and VMP
- [Full modpack](full-pack.md) compares Takt on and off with five Carpet players and two warm-up lengths
- [Piglin Donjon](piglin-donjon.md) compares the structure index with linear search under sustained spawn checks
- [Mod versions](mod-versions.md) lists tested builds and overlapping patches
- [Experiments](../README.md#experiments) covers individual patches and prototypes

## Compare builds under load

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
Use an even repeat count so each variant runs first equally often

The mixed workload targets 20 TPS by default. Compare p99 and the longest tick against the 50 ms budget. Add `--sprint` to
measure uncapped TPS. Background workers get less wall time between ticks. Use a new output directory for each mode

Set per-variant switches with `--variant-config takt=/bench/takt.properties`. For the performance baseline, set
`rule.netherfarm=false` and leave the default patches enabled. Each run starts from the same verified world and mod
files. The fixture manifest records each JAR's SHA-256 and the world hash. Keep it with the results.
Compare waypoint arrivals, kills, harvests and placements before comparing tick times. If the source server has
Spark, add `--spark` for a local profile

The probe records tick durations, start times, allocations and CPU time. For runs with `--jfr`, compare heap after GC
and pause duration. Check how many ticks at or above p99 overlap a GC pause

```sh
python scripts/benchmark_report.py /bench/mixed-run --jfr-tool /jdk/bin/jfr
```

For fresh chunk generation, install Chunky and use `--workload worldgen`. Pick a dimension, center and radius outside
the mixed workload area and a separate output directory. Worldgen reports elapsed time and processed chunks separately

## Run a stress scenario

Use the same verified fixture. The runner builds an arena above prepared Overworld chunks and spawns entities in each
run's copy. Only the bridge scenarios need a Carpet player to lure cows with wheat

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

```sh
python scripts/server_benchmark.py --java /jdk/bin/java --cpus 0,2,4 run \
  --fixture /bench/fixture --output /bench/item-stress \
  --probe build/libs/takt-benchmark-probe.jar \
  --workload stress --scenario moving-drops \
  --variant A=/bench/control.jar --variant B=/bench/candidate.jar \
  --warmup 1200 --ticks 2400 --repeats 2 --jfr
```

The report compares populations before and after the sample. It counts crossings, distinct cows that crossed, hopper
transfers and merges. Fixed drop populations use Vanilla’s special pickup delay to block pickup and merging. Use
`item-merging` for normal stack merging

Each water channel returns drops to the same lane after the dry runout. The report counts passes, moving items and
changes in item units or entity counts. Recycling commands run inside the sample

Placements are fixed. Compare actual AI, falls and item movement across runs. Keep warm-up and measurement within 5,400
ticks total so the drops and timed fire setup stay active
