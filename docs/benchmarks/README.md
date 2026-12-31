# Takt benchmarks

[Project README](../../README.md) · [Mod versions](mod-versions.md) · [Experiments](../README.md#experiments)

- [Full modpack](full-pack.md) tests Takt with five Carpet players and two warm-up lengths
- [Piglin Donjon](piglin-donjon.md) compares indexed and linear spawn checks
- [Server performance mods](server-mods.md) covers planned 20 TPS and uncapped tests

## Compare builds under load

Follow the [development setup](../development.md#run-the-project-checks). Use a local Fabric server with Carpet and
Fabric API. Choose three CPU indexes on separate physical cores with `--cpus` (default `0,2,4`)

```sh
./gradlew jar benchmarkProbeJar
python -m tools prepare --source .local/source
python -m tools bench mixed --plan
python -m tools bench mixed --output mixed-run --jfr
python -m tools report mixed-run
```

`prepare` creates `.local/fixtures/modpack`. Switch fixtures with `--fixture NAME`.
Each JVM gets a temporary copy after world and mod hash checks. Use `--keep-server` to retain it.
Choose a fresh output name under `.local/results/`

- `--feature mixin.pistonmovement` turns the feature off in A and on in B. This is the default for `pistons`,
  `piston-farm` and `piston-single`. `--no-feature` compares against a server without Takt
- `--feature mixin.tnt` compares the disabled group with its defaults. `--feature mixin.tnt.damage` isolates damage.
  The runner clears inherited overrides. Preview each JAR's settings with `--plan`
- `--baseline .local/reference.jar` compares a reference JAR with the current build or `--build PATH`.
  `--config A.properties B.properties` compares two configs on one build. The runner rejects ineffective changes
- `--minimal` loads Carpet and Fabric API. Adjust with `--with ID` or `--without ID`. `--matrix` tests all four
  Lithium/VMP combinations. Removing mods that own blocks or points of interest can invalidate the world
- `--load sticky-blocks=2` sets two sticky blocks per row (range 0 to 10). Each load adds four JVMs per mod set.
  Preview two loads with `python -m tools bench pistons --load sticky-blocks=2 --load sticky-blocks=6 --plan`
- `--sprint` uncaps the server. TNT and pistons require it
- `--order ABBA` starts with the baseline and `--order BAAB` with the candidate. Otherwise `--output` seeds the
  matrix order. Use the same name for preview and execution
- `--order AAAA` or `--order BBBB` runs one variant four times and reports the spread (highest / lowest minus one).
  Required untimed replays still check both variants
- `vertical` needs probes and a candidate in `.local/experiments/vertical/`. Its 200 TPS target lets C2ME activate
  the trigger chunk. `--no-sprint` selects 20 TPS. All four placement, RNG and block-state checks must pass before
  `vertical.json` appears
- `worldgen` warms up Chunky in the same dimension, then times a separate region. The warm-up radius is at most
  96 blocks. The two circles have a gap of 1,024 blocks. Use `--plan` to check both regions against the saved world

By default, four JVMs per tick comparison each run 7,200 warm-up ticks and 2,400 measured ticks (six and two minutes
at 20 TPS). The runner freezes builds and probes, checks mods and settings before warm-up and writes
`taktbench-complete` after shutdown and validation. Incomplete runs, wrong order or unequal work suppress medians.
Offline reports need the saved metric schema. Remeasure older runs without it

ABBA and BAAB pair runs 1 and 4, then 2 and 3. The report flags differences of at least 20% (2x for the worst tick).
Try the opposite order if controls drift

### Chunk generation

```sh
python -m tools bench worldgen --center 4096 4096 --radius 192 --plan
python -m tools bench worldgen --center 4096 4096 --radius 192 --output nether-abba
```

Choose ungenerated terrain. Chunky counts processed chunks, including positions it skips.
The runner checks both counts across runs and reports startup and warm-up separately.
Only the second region contributes to chunks per second and process CPU time

With an empty template cache, Takt may still be converting structures during measurement.
Record the cache state when comparing runs

### Check warm-up

```sh
python -m tools bench tnt-waves --baseline .local/reference.jar --order AAAA --output waves-reference
python -m tools bench tnt-waves --baseline .local/reference.jar --order BBBB --output waves-candidate
python -m tools bench tnt-waves --baseline .local/reference.jar --order AAAA --continuous --output waves-long
```

`--continuous` runs `tnt-waves` in one sprint with 40,800 warm-up ticks and 12,000 measured ticks. Profiles cover
the whole sprint. The report checks the shared boundary and shows the gap between tick starts there

Across fresh JVMs, compare late warm-up with each measurement half (1,200 ticks or 6,000 with `--continuous`). TNT
reports separate setup, blast and other ticks

- `jitMillis` sums compiler time across JVM threads per 600 ticks. It can exceed elapsed time. `-1` means
  unavailable
- `taktbench-host.json` records logical CPU load, available memory and supported Linux temperatures. Windows reports
  each selected core's performance relative to nominal frequency. Missing counters show `n/a`
- `taktbench-background.json` ranks up to five other processes by CPU time. Only processes present at both
  boundaries qualify

Host samples include console latency. Vertical scans sample both phases together. Chunky has no tick probe or JIT
windows

### Read the results

Check the five Carpet players' waypoints, kills, harvests and placements before comparing timings

The 2,399 intervals between 2,400 tick starts include waits. Check p50, p95, p99, the longest interval, first tick
duration and the count at or above 100 ms alongside CPU time and allocations

`--jfr` shows heap after GC, pause lengths and overlap with ticks at or above p99. `--spark` adds a local profile if
Spark is installed

```sh
python -m tools report mixed-run --jfr-tool /jdk/bin/jfr
```

## Replay a behavior change

`replay` compares two fresh Fabric servers with seed 321, one probe and one mod set without warm-up or timing

```sh
python -m tools replay all --plan
python -m tools replay all --output behavior
python -m tools report behavior
python -m tools replay pistons --matrix --feature mixin.pistonmovement
python -m tools replay tnt --matrix --feature mixin.tnt
python -m tools replay tnt-carpet --pack --feature mixin.tnt.rays
python -m tools replay cold-access --with c2me
```

Replays load Fabric API and Carpet by default. `--with ID` adds a mod and `--pack` loads the fixture's mods. Build,
feature and config options follow `bench`

- `pistons` checks displacements and ordered movement hashes for two stacks of 3,000 TNT in open space and against a
  wall
- `tracking` adds VMP and skips matrix entries without it. It checks later visits against VMP's initial order
  through the tick 200 handoff, a section change, removals and a new arrival
- `path` checks retries, bridge closures and shifted routes
- `inventory` checks listener order and the repeatable powder criterion when present
- `save-phase` checks current and previous player NBT across four saves. The CSV's write phase includes compression
  and sync
- `donjon` compares indexed and linear lookups at 59,734 positions using the local piece boxes in
  `.local/experiments/donjon/donjon-boxes.csv`
- `cold-access` requests structure references twice before loading six fresh Nether chunks. Server waits include
  nested work
- `tnt` runs the [TNT parity check](#tnt-explosions) without timed waves. Compare within each mod set because
  Lithium can change block and drop hashes and the next RNG draw
- `tnt-carpet` checks six `ServerLevel.explode` calls with `optimizedTNT`, ordered positions, RNG and nearby
  packets. It varies player distance, `tntRandomRange`, `mergeTNT` and block damage without ticking or merging primed
  entities

The report rechecks `taktbench-replay.json` separately from CSV diagnostics. Missing traces or changed observations
fail the comparison

## Run a stress scenario

See [Add a benchmark scenario](../development.md#add-a-benchmark-scenario) to define another workload

The runner checks populations and items in a fresh arena at setup, after warm-up and at the end. Only bridge
scenarios need a Carpet player. Only TNT runs outside the Overworld

- `fire` burns 240 regenerating sheep for 12,000 ticks
- `flock` keeps 320 chickens in a pen
- `drops` places 2,304 netherrack items on the ground
- `moving-drops` sends 2,304 items through 288 packed-ice water channels with a dry runout
- `bridge` lures 12 cows across a one-block-wide crossing. `bridge-drops` adds items on and below it
- `combined` runs `fire`, `flock`, `drops` and the item-covered crossing
- `hopper-transfer` links barrels through 64 hoppers with 24 stacks per source barrel. `hopper-idle` locks them
- `item-merging` spawns single items at age -6,000 in 36 cells
- `pistons` moves colored concrete every 20 ticks. [`piston-farm`](#piston-farm) adds ten sticky blocks per lane.
  [`piston-single`](#piston-farm) powers each piston separately at four-block intervals
- [`tnt`](#tnt-explosions) includes large bursts. [`tnt-waves`](#small-tnt-waves) skips them.
  [`tnt-drops`](#explosion-drops) groups interactions by stack count

```sh
python -m tools bench moving-drops --feature mixin.watercurrent --output item-stress --sprint --jfr --movement-queue
```

Fixed drops never expire and can't merge or be picked up. Use `item-merging` for normal merges

`moving-drops` returns items to their lanes on a fixed schedule. Before comparing TPS, check passes, moving items,
item units, entity counts and `flow_recycled`

With `--sprint`, `moving-drops` freezes the world before spawning items. Each sprint adds one transition tick before
refreezing. The runner verifies elapsed game time at all three boundaries and rejects returns on either transition
tick

## Piston farm

```sh
python -m tools bench piston-farm --output piston-farm-lithium
python -m tools bench piston-farm --without lithium --output piston-farm-plain
python -m tools bench piston-single --baseline .local/reference.jar --output single-strokes
```

Sixteen sticky pistons move alternating slime and honey rows every 20 ticks. The pack checks blocks and vacated
space at both ends of each stroke. Measurement requires 1,920 pushes and 1,920 returns

Compare `resolutions`, `movements` and `airNeighbors` in `taktbench-pistons.json` first. Don't add `resolveNanos` to
`moveNanos`, which includes resolution inside `moveBlocks`. Extension checks also resolve before the event. Tick
times include moving block entities, redstone and position checks

Join `taktbench-pistons.csv` and `taktbench-ticks.csv` by zero-based `index`.
Use `pushes` and `pulls` to locate strokes, then check JFR for overlapping pauses

For `piston-single`, isolate the front block read with a reference JAR that retains event deduplication but omits
the moving head check. On push ticks compare total duration and `checkNanos` (all of `checkIfExtend`). Only a false
`resolve` result counts as `blocked`

Compare `pistonTicks` and `tickOrder` hashes across runs. `pistonListeners` and `otherListeners` count world border
registrations by moving pistons and other block entity tickers. Both stay zero without Lithium's border cache

## TNT explosions

See the [explosion experiments](../experiments/explosions.md) for blast costs and the
[piston experiments](../experiments/pistons.md) for movement

Use the probe, `--sprint` and a disposable Nether reaching Y 223. Setup replaces blocks around (648, 208, 8). Each
20-tick wave pushes 12 TNT and detonates a separate charge for drops. The runner checks pushes, drops and explosions
during warm-up and 120 measured waves

```sh
python -m tools bench tnt --feature mixin.tnt.damage
```

Two untimed JVMs compare ordered hits, damage, success flags, impulses, velocities, block changes, drops and the
next RNG draw. Mismatches stop the comparison. Reports recheck `parity/`

Each timed JVM omits trace hooks and seeds explosions by index within a tick. After the waves it fires two 10,000
TNT bursts without drops. Each burst must finish in one tick. Only explosion counts are checked for bursts. Hitting
the command limit during setup or waves invalidates the run. During a burst it invalidates only that burst's timing

Reports cover waves. For bursts, read `first-ticks.csv` and `repeat-ticks.csv` for duration and `*-metrics.json` for
CPU and allocations

### Small TNT waves

```sh
python -m tools bench tnt-waves --output visibility
python -m tools bench tnt-waves --baseline .local/reference.jar --output floor
```

`tnt-waves` runs parity and waves with `mixin.tnt.visibility` as the default switch. Join `taktbench-waves.csv` and
`taktbench-ticks.csv` by zero-based `index`. Compare median times for setup (`spawned`), detonations (`blasts`) and
other ticks separately. Use setup as a control for ray changes

Compare targets with `getSeenPercent` calls (`tntTraces`). `tickBytes` measures server thread allocations. Windows
`cycles` (`QueryThreadCycleTime`) and Linux `cpuNanos` exclude work between ticks. Use `serverCpuNanos` for the
whole window

### Explosion drops

```sh
python -m tools bench tnt-drops --output drops
python -m tools bench tnt-drops --baseline .local/reference.jar --output iterator
```

`tnt-drops` toggles `mixin.tnt.drops`. Supply a baseline to compare build defaults. The isolated charge breaks one
netherrack block. The other twelve charges cover empty and multi-stack drops

Compare `taktbench-drops.csv` in file order, including counts and spawn-order hashes. Group by `stacks` and compare
the same phase across runs. Total `nanos` and `bytes` include loot generation (`loot`), merging (`collect`) and
spawning (`spawn`)

## Trace movement queues

In the [stress example](#run-a-stress-scenario), replace `mixin.watercurrent` with `mixin.entitymovement` (off in A,
on in B). Repeat both orders without `--movement-queue` for throughput

On Java 25 the trace opens `java.util` to track array capacity across additions and clears. The first addition sets
initial capacity

Read `taktbench-warmup-ticks.csv` and `taktbench-ticks.csv` separately. If the queue grew on a tick at or above p99,
check preceding work and GC overlap with `--jfr` before attributing the spike to queue growth
