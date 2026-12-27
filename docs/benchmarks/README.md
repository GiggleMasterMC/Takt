# Takt benchmarks

[Project README](../../README.md) · [Mod versions](mod-versions.md) · [Experiments](../README.md#experiments)

- [Full modpack](full-pack.md) compares Takt on and off with five Carpet players and two warm-up lengths
- [Piglin Donjon](piglin-donjon.md) compares the structure index with linear search during spawn checks
- [Server performance mods](server-mods.md) outlines the planned 20 TPS and uncapped comparisons

## Compare builds under load

Check the [existing traces](../../CONTRIBUTING.md#investigate-slower-ticks) first. Use a short profile to answer a
specific question. To [compare builds](../../CONTRIBUTING.md#before-opening-a-pr), start with a local
[Fabric server](../server.md#install) and Carpet. Choose three CPU indexes on separate physical cores. Keep the
source, fixture and output in separate directories. Set `JAVA_HOME` to JDK 25 or provide `--java` explicitly

```sh
./gradlew benchmarkProbeJar
python scripts/server_benchmark.py --cpus 0,2,4 prepare \
  --source .local/source
python scripts/server_benchmark.py --cpus 0,2,4 run \
  --output .local/results/mixed-run \
  --probe build/libs/takt-benchmark-probe.jar \
  --variant A=.local/control.jar --variant B=.local/candidate.jar \
  --warmup 7200 --ticks 2400 --repeats 2 --jfr
```

`prepare` creates a fresh world in `.local/fixtures/modpack`. Use `--fixture` on both commands to select another
directory. Each JVM gets a temporary copy under `.local/runs/`. The runner keeps inputs, logs, measurements and
requested profiles in the new output directory. Add `--keep-server` to `run` only when debugging

Variant names must be unique ignoring case. The runner reserves `probe` and checks the world, JAR and config hashes
before starting a fresh JVM with an 8 GiB heap limit.
With two variants, `--repeats 2` runs A/B then B/A. Keep all four runs and traces

The runner writes `taktbench-complete` after the server stops and the results pass validation. The report checks
the files again. If a run fails validation or lacks the marker, the report excludes it from medians and exits
with status 1. This also applies to older runs without a marker

- To test Takt against a control with only the probe added, replace both `--variant` arguments with
  `--without-takt --variant takt=.local/takt.jar`
- Use `--variant-config takt=.local/takt.properties` to change one variant. For the baseline, keep default patches
  enabled and set `rule.netherfarm=false`
- Mixed and stress runs target 20 TPS. Compare p99 and the longest tick against 50 ms. Add `--sprint` for uncapped
  TPS in a new output directory. Background workers get less time between ticks
- For fresh chunks, install Chunky and use `--workload worldgen` in a separate output directory. Pick a dimension,
  center and radius outside the mixed workload. Compare elapsed time and chunks processed

The mixed workload uses five Carpet players. Two walk separate routes, one fights husks, one harvests wheat and
one places blocks. Check both waypoint counts, kills, harvests and placements before comparing tick times

The probe records tick durations, start times, allocations and CPU time. Intervals between tick starts include waits.
For 480 ticks the report shows 479 intervals, their p50, p95 and p99, the longest interval with tick numbers and the
first tick's duration, and how many intervals lasted at least 100 ms (two ticks at 20 TPS)

With `--jfr`, compare heap after GC, pause durations and how many ticks at or above p99 overlapped a pause.
Add `--spark` for a local profile if the server has Spark

```sh
python scripts/benchmark_report.py .local/results/mixed-run --jfr-tool /jdk/bin/jfr
```

## Run a stress scenario

Keep warm-up and measurement within 9,600 ticks total. Try a short run first. The runner builds each arena in a
fresh fixture copy and checks populations and items at setup, after warm-up and at the end. Only bridge scenarios
need a Carpet player. All scenarios except TNT run in the Overworld

- `fire` keeps 240 sheep burning with regeneration. Both effects last 12,000 ticks
- `flock` keeps 320 chickens ticking in a fenced pen
- `drops` spaces 2,304 netherrack items on the ground
- `moving-drops` sends 2,304 block items through 288 water channels over packed ice with a dry ice runout
- `bridge` lures 12 cows back and forth with wheat across a one-block-wide crossing
- `bridge-drops` adds items on the crossing and a separate field of drops below
- `combined` (default) runs `fire`, `flock`, `drops` and the item-covered crossing together
- `hopper-transfer` uses 64 active hoppers, each feeding an empty barrel from a barrel with 24 stacks
- `hopper-idle` locks the same 64 hoppers with the same starting inventories
- `item-merging` spawns waves of single items at age -6,000 in 36 separate cells
- [`tnt`](#tnt-explosions) checks repeated detonations, block drops and two bursts of 10,000 TNT

```sh
python scripts/server_benchmark.py --cpus 0,2,4 run \
  --output .local/results/item-stress \
  --probe build/libs/takt-benchmark-probe.jar \
  --workload stress --scenario moving-drops \
  --variant A=.local/takt.jar --variant B=.local/takt.jar \
  --variant-config A=.local/queue-off.properties --variant-config B=.local/queue-on.properties \
  --warmup 7200 --ticks 2400 --repeats 2 --sprint --jfr --movement-queue
```

The report counts crossings, distinct cows that crossed, hopper transfers and merges. Fixed drops have unlimited
lifetime and a pickup delay that prevents pickup and merging. Use `item-merging` for normal merges

In `moving-drops`, commands return items to the same lane after the runout during measurement. Compare passes,
moving items, item units, entity counts and `flow_recycled` before comparing TPS

With `--sprint`, `moving-drops` freezes the world before spawning items. Each sprint adds one transition tick before
the next freeze. The runner checks elapsed game time at all three boundaries and rejects returns on either transition
tick. Use multiples of five for warm-up and measurement

## TNT explosions

The [explosion experiments](../experiments/explosions.md) cover block rays, drops, damage and knockback.
The piston feeds charges into the test. For movement costs, see the [piston experiments](../experiments/pistons.md)

Use the probe, `--sprint` and a disposable Nether reaching Y 223. Setup replaces blocks around (648, 208, 8).
Each 20-tick wave pushes 12 TNT with a piston. A separate charge breaks netherrack outside the stack to count drops
before cleanup. The runner checks pushes, drops and explosions in both intervals. Use multiples of 20 for both

```sh
python scripts/server_benchmark.py --cpus 0,2,4 run \
  --output .local/results/tnt --probe build/libs/takt-benchmark-probe.jar \
  --workload stress --scenario tnt --variant A=.local/reference.jar --variant B=.local/candidate.jar \
  --variant-config A=.local/reference.properties --variant-config B=.local/candidate.properties \
  --warmup 7200 --ticks 2400 --repeats 2 --sprint
```

The probe seeds explosions by index within each tick. After the waves the runner disables drops and fires 10,000 TNT
at 49 positions above obsidian with four glass blocks and three iron golems. It repeats the setup in the same JVM.
Each burst must finish in one tick. Read `first-ticks.csv` and `repeat-ticks.csv` for durations and the matching
`*-metrics.json` files for CPU and allocation. The normal report covers only the waves

## Trace movement queues

In the [stress example](#run-a-stress-scenario), set `mixin.entitymovement=false` in A and `mixin.entitymovement=true`
in B. Keep everything else identical. Repeat both orders without `--movement-queue` to compare throughput

On Java 25 the trace opens `java.util` to read the backing array length after each movement. The first addition sets
the initial capacity. The probe tracks capacity across clears, additions, peak size and growths per tick

Read `taktbench-warmup-ticks.csv` and `taktbench-ticks.csv` separately. The report counts growths on ticks at or
above p99 in each window. Check GC overlap with `--jfr` and inspect the preceding work before attributing a spike
to queue growth
