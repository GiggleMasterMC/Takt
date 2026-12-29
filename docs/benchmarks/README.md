# Takt benchmarks

[Project README](../../README.md) · [Mod versions](mod-versions.md) · [Experiments](../README.md#experiments)

- [Full modpack](full-pack.md) compares Takt on and off with five Carpet players and two warm-up lengths
- [Piglin Donjon](piglin-donjon.md) compares the structure index with linear search during spawn checks
- [Server performance mods](server-mods.md) outlines the planned 20 TPS and uncapped comparisons

## Compare builds under load

Use the [development setup](../development.md#run-the-project-checks) and a local Fabric server with Carpet
and Fabric API. Choose three CPU indexes on separate physical cores with `--cpus` (default `0,2,4`)

```sh
./gradlew jar benchmarkProbeJar
python -m tools prepare --source .local/source
python -m tools bench mixed --plan
python -m tools bench mixed --output mixed-run --jfr
python -m tools report mixed-run
```

`prepare` generates a fresh world under `.local/fixtures/modpack`. Pass `--fixture NAME` to prepare or run another
fixture. Its world and mod inventory must match the recorded hashes. Each JVM gets a disposable working copy.
Use `--keep-server` only for debugging. Use a fresh output name under `.local/results/` for each comparison

- `pistons`, `piston-farm` and `piston-single` toggle `mixin.pistonmovement` by default. Use `--no-feature` to compare
  A without Takt against B with the current build. Other scenarios default to that comparison
- `--feature mixin.pistonmovement` disables the feature on A and enables it on B using the same build.
  The runner reads IDs, groups and defaults from each JAR. It clears inherited Takt overrides in the working copy
- `--feature mixin.tnt` compares the disabled group with its defaults. Use `--feature mixin.tnt.damage` to
  change only damage. Add `--plan` to inspect the effective switches before starting a server
- `--baseline .local/reference.jar` compares a reference with the current build. Select another candidate with
  `--build PATH`. For two complete boolean configs use `--config A.properties B.properties` on a shared build.
  The runner rejects pairs that leave every optimization unchanged, such as toggling damage under a disabled group
- `--minimal` selects Carpet and Fabric API. Use `--with ID` and `--without ID` to adjust the selection.
  `--matrix` runs the four Lithium/VMP combinations. Keep the full pack for a world built with modded blocks
  and points of interest. Removing their mods can invalidate the saved world
- `--load sticky-blocks=2` sets the number of sticky blocks per piston row (0 to 10). Repeat the option to
  compare specific loads. Each selected load gets four runs in every selected mod environment.
  Use `python -m tools bench pistons --load sticky-blocks=2 --load sticky-blocks=6 --plan` to preview eight JVMs
- `--sprint` runs uncapped. At 20 TPS each JVM takes six minutes to warm up and two minutes to measure.
  TNT and piston scenarios require sprint
- `--order ABBA` starts with the baseline. `--order BAAB` starts with the candidate. A and B keep their
  builds and settings. By default the runner uses the result name as a random seed to choose one order
  for the whole matrix. Use the same `--output` for preview and execution
- `--order AAAA` or `--order BBBB` measures one variant in four fresh JVMs. The runner still checks both
  variants in untimed replays where required. Controls are opt-in. The report shows all four measurements
  and their spread (highest divided by lowest, minus one)
- `vertical` needs the local fixed-order probes and candidate in `.local/experiments/vertical/`. It targets
  200 TPS so C2ME can activate the trigger chunk inside the measurement. Use `--no-sprint` for 20 TPS.
  The runner writes `vertical.json` only after all four placement, RNG and block-state checks pass
- `worldgen` uses Chunky completion time. Choose `--dimension`, `--center X Z` and `--radius` outside the prepared
  workload. Compare the same number of chunks. This measurement has no fixed tick window

Each tick comparison starts four JVMs. By default each warms up for 7,200 ticks and measures 2,400.
The runner freezes the builds and probe, records the effective mod and feature states and checks the requested
settings before warm-up. It marks a run complete with `taktbench-complete` after shutdown and validation.
The report withholds medians for incomplete runs, wrong order or unequal work. It reads the saved metrics and
units from the manifest, so you can remove or change a scenario and still inspect its runs. Results predating
the metric schema need a new run

For ABBA and BAAB the report compares runs 1 and 4, then 2 and 3. A warning marks the slower run
when its time is at least 20% higher than the faster one. For the worst tick the threshold is 2x.
These are review thresholds. Both samples stay in the report. If the controls move with the target,
check the other starting order before attributing the difference to the patch

### Check warm-up

```sh
python -m tools bench tnt-waves --baseline .local/reference.jar --order AAAA --output waves-reference
python -m tools bench tnt-waves --baseline .local/reference.jar --order BBBB --output waves-candidate
python -m tools bench tnt-waves --baseline .local/reference.jar --order AAAA --continuous --output waves-long
```

`--continuous` runs `tnt-waves` in one sprint. At tick 40,800 the probe reads the scoreboard and JVM counters.
The next 12,000 ticks count towards the result. The probe writes both windows after tick 52,800.
Host load and optional profiles cover the whole sprint. The report checks that the two windows share a
boundary and prints the time between the last warm-up tick start and the first measured tick start

Compare the end of warm-up with each half of the measurement (1,200 ticks by default, 6,000 with
`--continuous`). For TNT waves the report splits each window into setup, blast and remaining ticks.
Check for the same trend across fresh JVMs.
`jitMillis` records aggregate JVM compiler time per 600 ticks. Concurrent compiler threads can exceed
elapsed time. The counter covers every method in the JVM. A value of -1 means the counter was unavailable

The tick runner saves warm-up and measurement counters separately. The host samples bracket the probe commands,
so they include console latency. `taktbench-host.json` records CPU load by logical processor, available memory
and CPU temperature when a supported Linux sensor is present. On Windows, processor performance is relative to
nominal frequency on each selected core. Missing counters appear as `n/a`. `taktbench-background.json` lists up
to five other processes by CPU time over the full workload. It covers processes present at both boundaries.
Vertical scans use one host sample across both phases. Chunky has no tick probe or JIT windows

### Read the results

The mixed workload uses five Carpet players. Two walk separate routes, one fights husks, one harvests wheat and
one places blocks. Check both waypoint counts, kills, harvests and placements before comparing tick times

The probe records tick durations, start times, allocations and CPU time. Intervals between tick starts include waits.
For 2,400 ticks the report shows 2,399 intervals, their p50, p95 and p99, the longest interval with tick numbers and the
first tick's duration, and how many intervals lasted at least 100 ms (two ticks at 20 TPS)

With `--jfr`, compare heap after GC, pause durations and how many ticks at or above p99 overlapped a pause.
Add `--spark` for a local profile if the server has Spark

```sh
python -m tools report mixed-run --jfr-tool /jdk/bin/jfr
```

## Replay a behavior change

Use `replay` to check one invariant before spending time on a full comparison. Each case starts two fresh
Fabric servers on seed 321. A and B use the same probe and mod set. The replays have no warm-up or timing verdict

```sh
python -m tools replay all --plan
python -m tools replay all --output behavior
python -m tools report behavior
python -m tools replay pistons --matrix --feature mixin.pistonmovement
python -m tools replay tnt --matrix --feature mixin.tnt
python -m tools replay tnt-carpet --pack --feature mixin.tnt.rays
python -m tools replay cold-access --with c2me
```

By default the replays use Fabric API and Carpet. Add individual mods with `--with ID` or select the fixture's
mod set with `--pack`. The build, feature and config options work as in `bench`. Tracking requires VMP, so
the runner adds it for that case and skips the two matrix entries without VMP

- `pistons` pushes two stacks of 3,000 TNT, each with 64 item stacks in the same section. It checks every
  displacement and compares ordered movement hashes separately for free space and a wall
- `tracking` follows 3,000 TNT through VMP's tick 200 handoff, a section change, 500 removals and a new arrival.
  VMP chooses the initial tracker order. Each run checks subsequent visits against that order
- `path` retries an unloaded target, closes and reopens a bridge and checks the nodes on shifted routes
- `inventory` verifies listener order across eight changes, including the repeatable powder criterion when present
- `save-phase` checks current and previous player NBT across four saves. The CSV separates capture, temp file,
  write and replacement. Write includes compression and sync
- `donjon` needs the local 14,867 piece boxes in `.local/experiments/donjon/donjon-boxes.csv`. It checks
  59,734 positions against linear search and records box checks for both lookup paths
- `cold-access` requests structure references twice for six fresh Nether chunks, then requests full chunks.
  The CSV includes status, tickets, elapsed time, CPU time and server thread waits. Waits include nested work
- `tnt` runs the [TNT parity check](#tnt-explosions) without the timed waves. Compare A and B within each
  mod combination. With Lithium the block and drop hashes and the next RNG draw can differ from a run without it
- `tnt-carpet` calls `ServerLevel.explode` with `optimizedTNT` and a player 96 or 16 blocks away.
  Check six Carpet calls, ordered positions, the next RNG draw per blast and the three nearby packet counts.
  The second pair sets `tntRandomRange` to 0.5 and enables `mergeTNT`. The last pair disables block damage.
  The replay exercises the explosion path only. It never ticks or merges primed entities

The report reads the recorded results again. A missing trace or changed observation fails the comparison.
Keep CSV diagnostics separate from the deterministic results in `taktbench-replay.json`

## Run a stress scenario

To add a workload, see [Add a benchmark scenario](../development.md#add-a-benchmark-scenario)

Each arena starts in a fresh copy of the fixture. The runner checks populations and items at setup, after
warm-up and at the end. Only bridge scenarios need a Carpet player. All arenas except TNT run in the Overworld

- `fire` keeps 240 sheep burning with regeneration. Both effects last 12,000 ticks
- `flock` keeps 320 chickens ticking in a fenced pen
- `drops` spaces 2,304 netherrack items on the ground
- `moving-drops` sends 2,304 block items through 288 water channels over packed ice with a dry ice runout
- `bridge` lures 12 cows back and forth with wheat across a one-block-wide crossing
- `bridge-drops` adds items on the crossing and a separate field of drops below
- `combined` runs `fire`, `flock`, `drops` and the item-covered crossing together
- `hopper-transfer` uses 64 active hoppers, each feeding an empty barrel from a barrel with 24 stacks
- `hopper-idle` locks the same 64 hoppers with the same starting inventories
- `item-merging` spawns waves of single items at age -6,000 in 36 separate cells
- `pistons` checks 16 sticky pistons moving different concrete colors out and back every 20 ticks
- [`piston-farm`](#piston-farm) adds ten slime or honey blocks to each lane
- [`piston-single`](#piston-farm) spaces the 16 pistons four blocks apart and powers each separately
- [`tnt`](#tnt-explosions) checks repeated detonations, block drops and two bursts of 10,000 TNT
- [`tnt-waves`](#small-tnt-waves) measures setup, visibility and drops without the two large bursts
- [`tnt-drops`](#explosion-drops) splits block interactions by the number of stacks spawned

```sh
python -m tools bench moving-drops --feature mixin.watercurrent --output item-stress --sprint --jfr --movement-queue
```

The report counts crossings, distinct cows that crossed, hopper transfers and merges. Fixed drops have unlimited
lifetime and a pickup delay that prevents pickup and merging. Use `item-merging` for normal merges

In `moving-drops`, commands return items to the same lane after the runout during measurement. Compare passes,
moving items, item units, entity counts and `flow_recycled` before comparing TPS

With `--sprint`, `moving-drops` freezes the world before spawning items. Each sprint adds one transition tick before
the next freeze. The runner checks elapsed game time at all three boundaries and rejects returns on either transition
tick. The return schedule stays fixed across variants

## Piston farm

```sh
python -m tools bench piston-farm --output piston-farm-lithium
python -m tools bench piston-farm --without lithium --output piston-farm-plain
python -m tools bench piston-single --baseline .local/reference.jar --output single-strokes
```

Sixteen sticky pistons move parallel rows every 20 ticks. Slime and honey alternate so neighboring rows stay
independent. Each row ends in a different concrete color. At both ends of a stroke the pack checks the piston,
every block in the row and the space left behind. The measurement requires 1,920 pushes and 1,920 returns

Check `taktbench-pistons.json` in each run directory. Compare `resolutions`, `movements` and `airNeighbors`
before comparing `resolveNanos` and `moveNanos`. The latter times `moveBlocks` including its own resolution.
Extension checks also resolve before the event. Adding the two times would count some work twice.
The tick samples include moving block entities, redstone and the position checks

Match the zero-based `index` in `taktbench-pistons.csv` to the data row in `taktbench-ticks.csv`.
`pushes` and `pulls` count calls to `moveBlocks` by direction. Use them to find the stroke, then compare
its resolver and movement times with the whole tick and any overlapping JFR pauses

For `piston-single`, use a reference JAR that keeps event deduplication and omits the moving head check
to isolate the extra read. Each sticky piston moves one concrete block. On rows with `pushes`, compare
the whole tick and `checkNanos`, the total time inside `checkIfExtend` including the front block read.
`blocked` counts calls that returned false from `resolve`. Checks skipped before `resolve` never count as blocked

Compare `pistonTicks` and the per-tick `tickOrder` hashes (position and direction) across runs.
`pistonListeners` and `otherListeners` count Lithium world border registrations from moving pistons
and other block entity tickers. Both counters stay zero without Lithium's border cache

## TNT explosions

The [explosion experiments](../experiments/explosions.md) cover block rays, drops, damage and knockback.
The piston feeds charges into the test. For movement costs, see the [piston experiments](../experiments/pistons.md)

Use the probe, `--sprint` and a disposable Nether reaching Y 223. Setup replaces blocks around (648, 208, 8).
Each 20-tick wave pushes 12 TNT with a piston. A separate charge breaks netherrack outside the stack to count drops
before cleanup. The runner checks pushes, drops and explosions in both intervals. The measured window contains 120 waves

```sh
python -m tools bench tnt --feature mixin.tnt.damage
```

Before warm-up, two separate JVMs run a controlled pair of explosions with drops enabled. The runner compares
the ordered hits, damage, success flags, impulses, resulting velocities, block changes, drops and the next RNG draw.
The report repeats that check from `parity/`. A mismatch stops the comparison. The four timed JVMs load no trace
hooks. Their 10,000-TNT bursts check explosion counts only

The probe seeds explosions by index within each tick. After the waves the scenario disables drops and fires 10,000 TNT
at 49 positions above obsidian with four glass blocks and three iron golems. It repeats the setup in the same JVM.
Each burst must finish in one tick. Read `first-ticks.csv` and `repeat-ticks.csv` for durations and the matching
`*-metrics.json` files for CPU and allocation. The report covers only the waves. A command limit during setup or
waves invalidates the run. A later limit in a burst invalidates that burst's timing even if all TNT exploded

### Small TNT waves

```sh
python -m tools bench tnt-waves --output visibility
python -m tools bench tnt-waves --baseline .local/reference.jar --output floor
```

`tnt-waves` runs the same parity check and waves. It toggles `mixin.tnt.visibility` unless you supply a
baseline or another feature. Match the zero-based `index` in `taktbench-waves.csv` to rows in `taktbench-ticks.csv`.
`spawned` marks setup and `blasts` marks detonations. The report compares median tick times for these two
groups and the remaining ticks separately. Use setup as a control when changing explosion rays

Compare TNT targets with calls to `getSeenPercent` (`tntTraces`). Each skipped call avoids a grid of rays.
`tickBytes` measures server thread allocations. Windows reports thread time in coarse steps, so the probe reads
`cycles` with `QueryThreadCycleTime`. Linux records `cpuNanos`. Both exclude work between ticks.
Use `serverCpuNanos` in the metrics file for the whole window

### Explosion drops

```sh
python -m tools bench tnt-drops --output drops
python -m tools bench tnt-drops --baseline .local/reference.jar --output iterator
```

`tnt-drops` toggles `mixin.tnt.drops`. Supply a baseline to compare two builds at their defaults.
The isolated charge breaks one Netherrack block. The other twelve charges give empty and multi-stack cases

Compare rows in `taktbench-drops.csv` in file order. Each explosion records its tick index, affected block
count, stack and item counts and a hash of item IDs, counts and block positions in spawn order.
`nanos` and `bytes` cover the whole block interaction, including loot generation (`loot`), stack merging
(`collect`) and item spawning (`spawn`). Group by `stacks` and compare the same phase across runs

## Trace movement queues

In the [stress example](#run-a-stress-scenario), set `mixin.entitymovement=false` in A and `mixin.entitymovement=true`
in B. Keep everything else identical. Repeat both orders without `--movement-queue` to compare throughput

On Java 25 the trace opens `java.util` to read the backing array length after each movement. The first addition sets
the initial capacity. The probe tracks capacity across clears, additions, peak size and growths per tick

Read `taktbench-warmup-ticks.csv` and `taktbench-ticks.csv` separately. The report counts growths on ticks at or
above p99 in each window. Check GC overlap with `--jfr` and inspect the preceding work before attributing a spike
to queue growth
