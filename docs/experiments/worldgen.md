# World generation and spawning

[Documentation index](../README.md) · [Piglin Donjon benchmark](../benchmarks/piglin-donjon.md)

## Chunk access

We compared Minecraft 26.3 with the transformed GameTest server classes. The local run used Lithium 0.26.6,
C2ME 0.4.2-alpha.0.126, VMP 0.2.0+beta.7.239 and ScalableLux 0.3.0-alpha.0.7 with Takt opt-ins enabled

### What a lookup does

- Vanilla `ServerChunkCache.getChunk` checks four entries by position and exact status on the server thread.
  On a miss with loading requested, it adds an `UNKNOWN` ticket, updates distances if needed and asks the
  holder for a future. A completed future can return immediately
- Lithium replaces that loop with four packed keys. On a miss, `getChunkBlocking` checks the holder and
  can use a completed status future. It suppresses repeated ticket refreshes at the same or weaker level
  within a tick. A stronger request can still need a ticket
- C2ME wraps the lookup. Its early return in `shortcutGetChunk` applies off the server thread. On the server
  thread, the holder check uses C2ME's managed level. Its holder can trigger deferred work and wrap an
  existing status future. Two different wrapper futures can refer to the same underlying work
- During a synchronous wait, `managedBlock` polls tasks and calls `waitForTasks` when idle. Time inside
  `getChunk` includes work on those tasks. Count the outer interval once and split it by activity

### Where to cut work

1. Both [piston loops](pistons.md#branch-center-reads) now pass the state tested by `isSticky` to the branch.
   This avoids a second `Level.getBlockState` call, which requests `FULL` for valid positions
2. In [TNT visibility](explosions.md#visibility-between-charges), a nonempty section can pass through
   `BlastGeometry.emptySection` and then `inspect` for the same target. Try scanning the bounded cells
   with the section already in hand. Preserve the empty fast path and recheck after each damage callback
3. Lithium's `traverseBlock` already reuses the last chunk. A position cache miss followed by a chunk change
   requests `FULL` with loading enabled. In a [separate burst](explosions.md#block-rays-and-chunk-reads),
   all 99 slow reads were first requests. The [activation trace](#cold-chunk-requests) shows what took time

### Cold chunk requests

Keep the loading call in Lithium's ray loop. We replayed the [1,200 explosions](explosions.md#chunk-activation)
in the full pack and traced the existing branches without a `getChunkNow` preflight. All 224,474 Nether reads
requested `FULL` with loading enabled in one tick. We grouped by chunk and checked C2ME's status future
before it was wrapped

| Caller and request             | Calls   | Lithium hits | Ready misses | Waits |
| ------------------------------ | ------: | -----------: | -----------: | ----: |
| Rays, 71 chunks                | 224,474 |      222,797 |        1,626 |    51 |
| Structure references, X 27..32 |       6 |            0 |            1 |     5 |
| Same references, same order    |       6 |            0 |            6 |     0 |
| Full chunks after references   |       6 |            0 |            0 |     6 |

Each ray wait belonged to a different chunk. All 51 holders had reached `INITIALIZE_LIGHT` at ticket level 34.
The request raised the target to level 33, which allows full access without block or entity ticks.
No second ray joined a pending future. Of 8,543 ms inside the calls, 8,398 ms went to `waitForTasks` and
126 ms to polling, including 1,357 successful polls. Only 18 ms fell outside `managedBlock`

After activation, `StructureManager.getAllStructuresAt` requested `STRUCTURE_REFERENCES` at Z 0 in the Nether.
The first pass spent 29 ms in `managedBlock`. Six positions exceeded Lithium's four slots on the repeat,
but every future was ready. Requesting `FULL` still required six promotions.
Keep the [structure lookup fallback](#natural-spawning-in-the-full-modpack)

### Work behind the waits

The longest wait, 3,388 ms at (36, 0), recurred at 3,148 ms with worker tracing. In that replay,
352 structure-start loading steps overlapped the wait along with terrain and feature generation.
While (33, 0) waited 1,342 ms, generating structure starts at (22, 0) took 1,133 ms. Worker spans overlap.
All 44 repeat ticket requests followed the wait for their chunk

The worker trace had a different blast spread (73 chunks, 54 waits, 373,630 pushes vs 379,493).
Use it to locate work only. Of 553 C2ME worker samples in JFR, 234 included feature generation and
175 included `EnvironmentScanPlacement`. The stacks also showed template conversion during structure loading

### Restoring saved structures

C2ME reads chunk NBT asynchronously and combines it with POI data. On a hit, Minecraft restores the saved
structure starts in `SerializableChunkData.read` before C2ME hands the chunk back to the server thread.
Timing the later `STRUCTURE_STARTS` step misses this work

In the first trace, C2ME returned chunk (36, 0) at `INITIALIZE_LIGHT` 35 ms after the read started.
The `FULL` request took 3,883 ms.
While it waited, workers spent 2,820 ms restoring (39, -11) and 3,120 ms restoring (35, 4). Those intervals
overlapped. The chunks contained 4,803 fortress pieces and 604 tower pieces respectively

We dropped the extra `FULL` request from the comparison. It let C2ME decorate (35, 0) and (35, -1) in either
order. The order flipped between runs, changing both RNG sequences and six block hashes. We requested
`FEATURES` in order instead (X 41 down to 18, Z -2 through 1), then `FULL` for the inner 44 chunks

B adds verified dimensions for six Nether Fortress Overhaul halls and three Dungeons and Taverns tower
templates. We checked 48 IDs against 52 distinct resources, including the converted halls. Only the
`mixin.structurebounds` table changed. Unknown resources still use Minecraft's loader

Each run used a fresh JVM, the same full pack and world, two C2ME workers and a 200 TPS target.
After 7,200 warm-up ticks we measured 2,400 ticks with the route in a single tick. Wait is the server
thread's `getChunk(35, -2, FEATURES)` call. CPU and allocations cover the whole process

| Run | Wait ms | Route s | Wall s |   TPS | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | ------: | ------: | -----: | ----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A |   3,250 |   14.72 |  26.79 |  89.6 |  0.356 |  0.746 | 14,783 |       12.58 |    7,718 |
| 1 B |   1,726 |   13.44 |  25.49 |  94.1 |  0.415 |  1.229 | 13,502 |       11.84 |    6,076 |
| 2 B |   1,206 |    9.60 |  21.65 | 110.9 |  0.258 |  0.525 |  9,652 |       11.39 |    5,780 |
| 2 A |   2,884 |   11.18 |  23.22 | 103.3 |  0.266 |  0.518 | 11,228 |       12.01 |    7,618 |

Keep the nine entries. Restoring 426 saved chunks loaded 30 templates instead of 39. None of the nine
loaded later on this route. The wait fell 46.9% and 58.2%, saving 8.7% and 14.2% on the route. Generating
432 new chunks still included the expensive [Sanctum conversion](#structure-template-conversion)

The p99 rose in both pairs. In the first pair, 18 and 21 of the 24 slowest ticks fell in the first 300 ticks,
including the route. Over the remaining 2,100 ticks p99 was 0.467 vs 0.473 ms and 0.293 vs 0.319 ms (A vs B).
The first B run had a 114 ms tick after the route and the second had a 113 ms tick before it.
We haven't isolated their cause

All four runs matched on the saved piece bounds and ordered junctions, 44 block hashes, 9,667 placements
and 6,673,506 RNG draws across 72 decorated chunks. Each logged the existing [missing pool](#piglin-camp-junction)

### Lighting and FULL promotion

Keep the existing light engine and ticket path. In one two-worker replay of the fixed route above, C2ME
scheduled ScalableLux tasks with a two-chunk lock radius. Each of 63 chunks ran one light task and one
`ServerAccessible.upgrade0`. The latter runs load callbacks on the server thread. This trace stops at
server availability and excludes packet delivery to players

| Light path        | Chunks | Median before task | Median in task | Task time during route |
| ----------------- | -----: | -----------------: | -------------: | ---------------------: |
| Saved light       |     27 |           25.41 ms |        0.95 ms |                1.84 ms |
| First lighting    |     36 |            0.22 ms |        2.38 ms |              209.10 ms |

ScalableLux restored section occupancy and checked edges for the 27 saved `FULL` chunks. It skipped missing
neighbors and pairs with no initialized light arrays. Each check can change light on both sides. Adjacent
tasks can see different neighbors. Of the 27 tasks, 25 finished before the fixed route started

The route took 13.17 s. The 38 `FULL` calls over 100 µs took 439 ms combined. First lighting accounted for
318 ms including scheduling. The longest delay before a task was 51 ms at (36, 0), with no other measured
chunk light task running. Conversion and promotion overlapped the calls for 12 and 13 ms respectively

ScalableLux skips empty sections and palettes without emitters. Finding 27,021 sources took 31.7 ms.
Propagation reads their states again from local sections. Even removing the whole scan would save only
0.24% of this route. All 44 chunks reported valid light. Block hashes, saved geometry and decoration RNG
matched the earlier run. The light samples are a baseline only

#### C2ME worker count

We replayed the same route once each with two, one and three regular workers, in that order. Each fresh JVM
used CPUs 0, 2 and 4, the same full pack, 7,200 warm-up ticks and 2,400 measured ticks at a 200 TPS target.
The extra urgent worker only takes priority 0. ScalableLux submits at priority 17

| Workers | Route s | Wall s |   TPS | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| ------: | ------: | -----: | ----: | -----: | -----: | -----: | ----------: | -------: |
|       1 |   11.61 |  23.93 | 100.3 |  0.336 |  1.099 | 11,816 |       11.82 |    5,980 |
|       2 |   10.25 |  22.49 | 106.7 |  0.355 |  0.795 | 10,482 |       11.94 |    6,098 |
|       3 |    9.29 |  21.44 | 111.9 |  0.278 |  0.470 |  9,443 |       10.38 |    6,044 |

Wait covers the start of the light step through entry into the ScalableLux task. Of 36 chunks needing
first lighting, 22 came from disk and 14 were new. All 108 tasks acquired their locks on the first attempt.
The other 27 chunks per run had saved light. Their edge checks account for every failed lock attempt

| Workers | Wait at (36, 0) | Max first light | Max edge check wait | Failed locks |
| ------: | --------------: | --------------: | ------------------: | -----------: |
|       1 |        0.073 ms |         0.92 ms |           312.87 ms |            0 |
|       2 |        0.070 ms |         5.62 ms |            31.02 ms |           35 |
|       3 |        0.066 ms |         0.87 ms |            53.22 ms |            3 |

The original 51 ms at (36, 0) predates the queue probe. We couldn't reproduce it. With three workers an
edge check at (41, -1) spent 51.09 ms between submission to C2ME and execution. No lock retry or JVM
safepoint overlapped that wait. Two workers ran other jobs. The trace doesn't explain the third worker's gap

With one worker, the edge check at (39, 0) queued for 311.58 ms. Other tasks occupied 311.50 ms, including
274.60 ms loading `mns:1_21_0/ruins/medium_blackstone` in (39, 3). This happened before the fixed route.
Moog's Structure Lib 4.1.1 resolves the template in `VersionAwareSinglePoolElement` and inherits
`SinglePoolElement.getBoundingBox`. Takt's exact class check excludes it. Adding a fingerprint alone won't help

Keep the scheduler unchanged. Three workers finished fastest here, but the earlier two-worker runs varied
by more than the gap. All runs matched the reference on 426 saved and 432 new chunks, saved geometry,
placement and RNG sequences, and block and light hashes for 44 chunks. Spark timed out reading world stats
once per run during the single long route tick. Timings came from the server probe

### Structure template conversion

On the fixed-order Nether route below, one of 869 C2ME worker samples included `getStartForStructure`.
Nine ended in `ArrayList.indexOfRange` while Structure Layout Optimizer built block palettes.
Many stacks ended inside DataFixerUpper before reaching the caller. We timed `updateToCurrentVersion`
directly in a separate run and read the calling thread's allocated bytes around each call

| Namespace         | Templates | Worker ms | GiB allocated |
| ----------------- | --------: | --------: | ------------: |
| `incendium`       |         9 |     3,506 |          9.58 |
| `nova_structures` |        50 |     2,611 |          5.23 |
| `mns`             |        11 |       473 |          0.68 |
| `minecraft`       |        50 |       0.1 |         <0.01 |

All 120 IDs were distinct. Another cache would miss every time. The 6.59 s total sums elapsed time across
threads and includes first-use setup and pauses. The 15.49 GiB measures cumulative allocation

`incendium:sanctum/top` alone took 2.33 s and allocated 6.67 GiB. Its NBT has data version 3578.
Keep Minecraft's data fixes for old inputs and pack overrides

The block hashes cover 44 inner chunks. A faulty diagnostic hook failed to load 59 structures and still
matched those hashes and the placement and RNG sequences. We discarded that run. The report now rejects
template load errors in the server log. All four timing runs and the corrected diagnostic passed.
The existing missing pool warning for `nova_structures:hamlet/jockey` occurred with both builds

#### Preconverted Sanctum template

The Incendium fork ran Minecraft's structure data fixes once on `sanctum/top.nbt`, then wrote data version
5023. The converted NBT matched the old template after migration, including list order, 815,936 blocks,
912 palette entries, 25 entities and 162 jigsaws. No other entry changed in the server JAR

We kept the new vertical scan and the template timer enabled for both variants on the same fixed-order
route. A used the original template and B used the converted one. Each run started from the same world
in a fresh JVM. All 120 template IDs, block hashes, placement sequences and RNG checks matched

| Run | Fix ms | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | -----: | -----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A | 2425.8 |  22.57 |  0.195 |  0.318 | 10,581 |       12.19 |    7,777 |
| 1 B | <0.015 |  20.56 |  0.169 |  0.289 |  8,568 |       10.11 |    4,720 |
| 2 B | <0.015 |  19.72 |  0.197 |  0.311 |  7,726 |        9.77 |    4,804 |
| 2 A | 2187.6 |  22.25 |  0.222 |  0.341 | 10,243 |       10.86 |    7,739 |

Fix time covers only the Sanctum data fix call. Its allocation fell from 6.80 and 6.77 GiB to 72 bytes
in both runs. CPU and KiB per tick cover the process. The tick requesting the entire region took 19.0%
and 24.6% less time. This measures a cold load of this particular template, once per JVM

#### Remaining templates

We timed Minecraft 26.3's structure data fixer after decompression. MiB counts bytes allocated on the calling
thread during one conversion. The numbers exclude reading, placement and chunk generation

| Incendium template             | Median ms | MiB |
| ------------------------------ | --------: | --: |
| `sanctum/bottom`               |       294 | 834 |
| `reactor/bottom_1`             |       209 | 653 |
| `castle/rooms/2x2/throne_room` |       200 | 554 |
| `arena`                        |       148 | 476 |
| `the_lab`                      |       157 | 439 |

Of the other 380 Incendium templates, 376 needed conversion. We warmed the entire set twice, shuffled it for
three passes and checked the 20 largest allocators seven more times against their preconverted copies

| Nova Structures template                         | Median ms |   MiB |
| ------------------------------------------------ | --------: | ----: |
| `donjon/frame/donjon_frame_3x3_foundation_1`      |     1,233 | 3,732 |
| `jungle_ruin/jungle_ruins_temple_main_bottom`     |     1,062 | 3,448 |
| `lone_citadel/frame/lone_citadel_frame_lower_1`   |       885 | 2,883 |
| `remnant/desert_remnant_basement`                 |       649 | 2,312 |
| `lone_citadel/frame/lone_citadel_frame_lower_7`   |       538 | 1,625 |

Nine Dungeons and Taverns JARs supplied 6,204 distinct templates. We warmed one small template per data
version, shuffled the full set with seed 42 and repeated the eight largest allocators twice. Of these templates,
6,096 predate version 5023, 34 match it and 74 are newer. Leave the newer versions intact

All 20 Incendium and 12 Nova samples matched the runtime conversion after serialization and reload, including
the current data version. Nova covered the eight largest allocators plus four templates from the fixed route.
The timing of a first load can mislead. One skeleton tower unit allocated 597 MiB on the original route
and only 9 MiB in the warmed scan

The rebuilt Sanctum JAR matched all 120 reference IDs, block hashes, placements and RNG draws. We then loaded
two 3x3 chunk squares per dimension in the same JVM. Each coordinate below is the first block on both axes.
Counts include dependencies and only show first loads. The two Overworld squares added no IDs from either pack

| Nether route | Incendium | Nova | Largest allocation per namespace       |
| ------------ | --------: | ---: | -------------------------------------- |
| Fixed        |         9 |   50 | Reactor bottom, fortress T-junction    |
| 4096         |        61 |   75 | Pipeline elbow, fortress crossing      |
| -4096        |       117 |   25 | Castle floor, piglin camp              |

Incendium loaded `reactor/bottom_1`, `arena` and `the_lab` on the fixed route. The large halls
come from Nether Fortress Overhaul 3.2.1. Its `nether_fortress_big_cross` alone took 390 ms and allocated
1,336 MiB in the warmed scan. Neither the Donjon foundation nor `sanctum/bottom` loaded on these routes

At (-4096, -4096) all 117 Incendium conversions came from the castle. Six floors accounted for 1,402 of
5,945 MiB allocated and 402 of 2,307 ms across workers. Start with `castle/floors/2x2_l3` and `2x2_l3_alt`.
Together they allocated 787 MiB and spent 225 ms in the fixer on that run. Worker calls can overlap

#### Reactor, Arena and Lab

The Incendium baseline already upgrades Sanctum. The candidate also upgrades the three templates above to
data version 5023. Only those entries changed among 3,642 files. Minecraft produced the same NBT in both
cases, including the order of 271,066 blocks, 12 entities and 16 jigsaws

Each pair used a fresh JVM per run, the same modpack world, 7,200 warm-up ticks and 2,400 measured ticks
at a target of 200 TPS. Fix ms sums the calls on worker threads. CPU and allocations cover the whole process

| Run | Fix ms | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | -----: | -----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A | 922.33 |  19.81 |  0.207 |  0.345 |  7,810 |        9.72 |    4,773 |
| 1 B |  0.015 |  19.23 |  0.248 |  1.872 |  7,237 |        9.14 |    4,001 |
| 2 B |  0.020 |  19.63 |  0.208 |  0.472 |  7,637 |        9.34 |    3,990 |
| 2 A | 817.76 |  19.97 |  0.187 |  0.329 |  7,973 |        9.69 |    4,802 |

All four runs loaded the same 120 IDs and matched the reference block hashes, placement order and RNG.
The three calls allocated 1.88 and 1.83 GiB on A and 216 bytes on B. The longest tick fell by 7.3% and 4.2%.
Both B runs had higher p99. In the first B run a 120 ms tick landed 408 ticks after the region load.
The second B run had no tick above 8 ms after the load. The logs do not identify the cause of the later spike

#### Nether Fortress Overhaul halls

The local candidate upgrades five `nether_fortress/halls/nether_fortress_big_*` templates in 3.2.1.
The T-junction and crossing used data version 4325. The straight and both turns used 4540. After the
upgrade to 5023 and a reload, all five matched Minecraft's runtime conversion, including 47,109 blocks
in order. The other 126 JAR entries kept their contents. Both builds use the same resource paths and
pack priority

Both variants ran with the three Incendium upgrades. The fixed route loads the T-junction and right turn.
100 ticks later the probe requests FEATURES for a 5x5 square around chunk (257, 257), then loads its inner
3x3 square in full. This reaches the crossing and left turn

The first B run loaded the straight on the first route. The check expected it on the second and stopped
before saving the block hashes. We repeated B and compared the full set of template IDs across both routes.
We still checked placements, RNG and block hashes separately for each route. Load time sums the two synchronous
chunk requests, excluding the gap between them

| Run | Load s | Fix ms | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | -----: | -----: | -----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A |  11.03 |  2,448 |  19.27 |  0.210 |  0.514 |  7,275 |       12.23 |    7,664 |
| 1 B |   9.06 |  0.026 |  18.60 |  0.212 |  0.540 |  6,602 |       10.75 |    5,098 |
| 2 B |   9.18 |  0.021 |  18.65 |  0.218 |  0.855 |  6,649 |       11.20 |    5,057 |
| 2 A |  11.00 |  2,489 |  19.45 |  0.202 |  0.835 |  7,458 |       12.21 |    7,565 |

Both A runs loaded the straight on the second route. Both complete B runs loaded it on the first.
All four loaded the same 263 distinct IDs overall. The 44 first-route and nine second-route block hashes
matched. The second route added 25 decoration sequences, 207 placements and 406,984 RNG draws, all identical
across runs. The checks do not cover the order of template requests outside those chunks

The five calls allocated 5.95 and 5.87 GiB on A and 360 bytes on B. Combined load time fell by 17.9% and
16.6%. Process allocations fell by about a third. The p99 rose by 0.026 and 0.020 ms

#### First request for the straight hall

The saved fortress in chunk (39, -11) already contains the straight at index 3,247 of 4,803 pieces.
When C2ME reads that chunk, `PoolElementStructurePiece` needs the bounding box. Takt checks the compressed
template against `takt-structure-template-sizes.tsv`. Only the original matched during the first comparison.
The upgraded NBT kept the same 25 x 15 x 40 dimensions but changed the bytes. That sent the request through
`SinglePoolElement.getBoundingBox` and the full template loader

With the original template the first load comes from Lithostitched's `findValidChildPiece` at (256, 260).
It calls `getShuffledJigsawBlocks` while testing a candidate. The saved start and the new start sit outside
the 53 chunks checked by the block hashes

We replayed the original once, then held the upgraded JAR fixed and varied only the SHA-256 for the
straight in a test copy of Takt. The crossing kept its original fingerprint throughout this check

| Hash for straight | First load | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | MiB/tick |
| ----------------- | ---------- | -----: | -----: | -----: | -----: | ----------: | -------: |
| Original          | Saved      |  22.53 |  0.322 |  1.752 | 10,537 |       13.39 |     4.97 |
| Updated           | New        |  20.04 |  0.196 |  0.335 |  8,048 |       12.02 |     5.01 |
| Updated           | New        |  19.17 |  0.227 |  1.055 |  7,169 |       12.02 |     4.98 |
| Original          | Saved      |  18.70 |  0.196 |  0.480 |  6,707 |       11.56 |     4.76 |

Across all five runs, 8,273 calls to shuffle jigsaw connectors and 211 selected single-pool pieces matched
in order for starts (256, 260) and (261, 245). The straight appeared in 12 candidate calls and no selected
single-pool piece in either new start. Block hashes and decoration RNG matched on both routes

The fingerprint moved the first load in both pairs. The p99 change reversed with run order. Removing both
region-load ticks from each sample gave 1.619 vs 0.314 ms and 0.726 vs 0.463 ms in run order.
The early request does not consistently predict slower ticks. The source of the remaining variation is open

Takt now accepts both verified hashes for the straight and the 43 x 15 x 42 crossing. We checked all 39 IDs
against both JARs, covering 41 distinct resources. Takt checks both hashes in one pass over the resource.
The GameTest switches between both known versions and an unknown one, then restores the original. Unknown
bytes, failed reads and world overrides still take the full loader

We replayed both routes once per JAR with the updated manifest and the four Incendium upgrades. Both runs
first loaded the straight and crossing while generating the fortress at (256, 260). All 53 chunk hashes,
97 decoration sequences (9,874 placements and 7,080,490 RNG draws) and both fortress traces matched the
reference. These runs checked load order and generation. The p99 comparison above used the earlier test builds

#### Piglin Camp junction

In Dungeons and Taverns 6.2.0, `piglin_camp/piglin_camp_1` and `piglin_camp/piglin_camp_2` each reference
the missing pool `nova_structures:hamlet/jockey` once. The existing `nova_structures:piglin_camp/jockey` pool
selects `jockeys/hoglin_jockey`, whose connector name matches both targets. Changing that link can place a new
piece and change later RNG draws. Keep it separate from conversion tests

### Vertical scans

`mixin.environmentscan` carries one block state into the next step. In an Incendium tree scan, for example,
the second test reads the block above the cursor. If the test fails, the cursor moves up to that same block.
C2ME's `MixinOffsetPredicate` already reuses the mutable position. It still reads the block twice

The shortcut requires a `WorldGenRegion`, an unrestricted vertical search and an `all_of` of vanilla block
matches starting at offsets zero and one step ahead. Remaining tests run in order at their own offsets.
Other scans stay with Minecraft. Check for mixins changing predicate behavior when testing another pack

We ran both paths before each placement on the same live Nether region with Lithium and C2ME.
All 1,565,976 scans agreed on the result, including 9,758 hits. Neither path drew from the placement RNG.
The shortcut handled 1,565,336 scans. Block reads fell from 71,394,249 to 51,200,707 (28.3%)

Separate parallel runs differed in 28 of 44 chunk hashes. For both timing pairs we requested `FEATURES`
in fixed order (X 41 down to 18, Z -2 through 1) before loading the inner 44 chunks. Each run used a fresh
JVM and a copy of the same world. All 44 block-state hashes matched across the four runs. Across 72 decorated
chunks the per-chunk sequences matched for 9,667 placements and 6,673,506 `WorldgenRandom.next` draws

Keep the shortcut on by default. Times cover 1,565,912 scans summed across workers, excluding placement callbacks

| Order | Off (ms) |  On (ms) | Time saved |
| ----- | -------: | -------: | ---------: |
| A/B   | 1,709.34 | 1,141.56 |      33.2% |
| B/A   | 1,679.99 | 1,191.85 |      29.1% |

The first two predicates share X and Z for the entire scan. Inside the write zone we resolve the chunk
once and read live states from it. Outside the zone and for later predicates, keep the region's bounds checks
and diagnostics. The pack's transformed `WorldGenRegion.getBlockState` still performed the same dependency
and status checks on each read

We repeated the fixed-order test with adjacent state reuse enabled in both variants. All block, placement
and RNG hashes matched again. The gain varied between pairs

| Order | Per read (ms) | Per scan (ms) | Time saved |
| ----- | ------------: | ------------: | ---------: |
| A/B   |      1,101.83 |      1,016.09 |       7.8% |
| B/A   |      1,212.54 |        834.38 |      31.2% |

#### Updating only the cursor height

Keep the current cursor update. Replacing it with `setY` saved 3.4% of worker time in A/B and cost 24.8% in B/A.
All four runs matched the reference for 1,565,912 scans, 9,667 placements, 6,673,506 RNG draws and 44 block hashes

`python -m tools bench vertical` uses the local fixed-order fixture. Each fresh JVM warmed up for 7,200 ticks
and measured 2,400 at a target of 200 TPS. An uncapped trial ended before C2ME activated the trigger chunk.
The probe requests the full region from the server thread in one tick. In each run the overload message followed
`SCAN_END 72` in the same second. The maximum includes waiting for generation across the region

| Run     | Scan ms | Wall s | p99 ms | Worst tick | Max ms | CPU ms/tick | KiB/tick |
| ------- | ------: | -----: | -----: | ---------: | -----: | ----------: | -------: |
| Current | 1,006.1 |  24.18 |   0.53 |      7,365 | 12,185 |       12.20 |    7,646 |
| setY    |   972.1 |  22.61 |   0.33 |      7,321 | 10,613 |       10.30 |    7,637 |
| setY    | 1,243.9 |  24.52 |   0.39 |      7,318 | 12,521 |       12.78 |    7,749 |
| Current |   996.5 |  22.53 |   0.34 |      7,324 | 10,539 |       12.10 |    7,693 |

Scan time sums worker measurements. CPU and allocated bytes cover the process

#### Repeated block states

Of 144 C2ME worker samples in biome decoration, 80 included `VerticalScan`. In 41 of those the top frame
was a tag or set membership test. Keep the first predicate's result while its block state stays the same.
Remember the last state rejected by the second predicate for this scan only. Move the cursor back only
when both match. A third test can still fail at one position and succeed at the next identical pair

We compared the previous scan (A) with this loop (B) on the same fixed-order region. Each fresh JVM used
the full pack, three logical CPUs, a 4 GiB heap and 7,200 + 2,400 ticks at 200 TPS. The two JARs differed
only in `VerticalScan.class`. All 44 block hashes and the per-chunk placement and RNG sequences matched
the reference across 1,565,912 scans, 9,667 placements and 6,673,506 draws

| Run | Scan ms | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | ------: | -----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A |   830.3 |  22.01 |  0.198 |  0.303 | 10,010 |       11.84 |    7,727 |
| 1 B |   679.3 |  21.59 |  0.171 |  0.313 |  9,592 |       11.48 |    7,806 |
| 2 B |   727.4 |  21.86 |  0.175 |  0.258 |  9,866 |       10.93 |    7,662 |
| 2 A | 1,059.6 |  23.03 |  0.208 |  0.374 | 11,028 |       12.60 |    7,819 |

Scan time fell by 18.2% and 31.4% across workers. The server requested the entire region in one tick.
That tick includes other generation work and accounts for most of the wall time difference. Process CPU
fell in both pairs. Allocation and p99 moved in opposite directions between pairs

## Saved Nether fortress chunks

A reload during a template read used to return the previous pack's dimensions to the in-flight caller.
The loader now checks that the result still belongs to the active pack. The regression test changes packs
while opening the stream and checks that the next lookup reads the replacement

Keep `mixin.structurebounds`. With C2ME and the full pack, Chunky loaded 749 saved chunks and generated none.
All 2,815 fortress pieces matched, including junctions. The patch skipped 39 template loads and conversions
on a cold cache. JVM allocation during the audit fell in both orders

| Cache | Patch | Loads | Conversions | Allocated GB | Audit max MSPT |
| ----- | ----- | ----: | ----------: | -----------: | -------------: |
| Cold  | Off   |   129 |         114 |        16.92 |         132.03 |
| Cold  | On    |    90 |          75 |        12.72 |         207.53 |
| Warm  | On    |     9 |           0 |        12.75 |          23.87 |
| Warm  | Off   |    11 |           0 |        17.24 |          65.80 |

The warm audit continued after the sprint until Chunky finished. The 207.53 ms peak has no JFR trace.
The change in peak tick time reversed with a warm cache

### Cold load with path and wait tracing

Keep checking for generated overrides. Caching a missing file could hide a new template. In both patched runs,
145 calls to `Files.notExists` across 39 paths took under 4 ms total on one C2ME worker. The generated directory
was absent. Both runs still skipped 39 loads and matched the geometry hash for all 2,815 pieces

Peak tick time rose in B/A and fell in A/B. One run recorded 67.65 ms of monitor contention in
`Chunky.GenerationTask.update`. No server-thread chunk wait entered `managedBlock` in any of the four audits

### Carpet approach without Chunky

Measure loading separately from entry. At 20 TPS with Chunky idle, the fortress chunk loaded with twelve
others at offset 44. A Carpet spectator crossed into it at offset 332. All four runs matched positions,
91 chunk coordinates, fortress geometry and the advancement. The route generated 32 chunks at the edge

Load ticks took 8.88 to 12.00 ms. Within five ticks either side of entry, peaks ranged from 4.33 to 7.43 ms.
Neither comparison showed a consistent gain across orders. The audit ring includes older ticks, so these
times come from the route probe

### Tick start intervals

Four gaps between tick starts reached 100 ms across six completed routes. Three overlapped GC. The 190.17 ms
gap came 67 ticks before entry with the patch on. That tick took 1.14 ms and no chunk arrived.
`MinecraftServer.waitUntilNextTick` requested a 38.98 ms park and returned after 188.88 ms. JFR showed no
overlapping GC and the audit found no synchronous chunk wait. The late wake-up remains unexplained

## Structure piece order

Keep the current order and bounds checks. Sorting 14,867 Donjon pieces by Y increased box checks and raised
random lookup time from 61 to 170 ns and 83 to 229 ns in two JVMs. Sorting used about 98 KB per index.
It helped some synthetic buckets of 16 pieces with mostly misses. Early exit took 194 ns versus 67 ns.
Unsigned and bitwise bounds timings overlapped. All results matched linear search

## Natural spawning in the full modpack

Keep `mixin.spawning`. Five Carpet players ran the [full-pack sprint](../benchmarks/full-pack.md) in both
orders on each build. Mean throughput rose 6.8% before the refactor and 8.3% after it. Server CPU and
allocation fell in all four pairs. JFR sampled `getChunkBlocking` under `getAllStructuresAt` in controls
and `getChunkNow` with the patch. All eight longest ticks overlapped GC

Each walker reached 27 waypoints. Harvests and placements held at 241 each. Husk kills ranged from 57 to 60.
With the patch on, the refactor gained throughput in one pair and lost it in the other. The mixed workload
had no samples in the structure index, so it cannot tell us what reusing offset arrays saves on large structures

Keep the ready-chunk shortcut narrow. In a five-chunk C2ME test the broader check cut lookup time from
62.23 to 52.39 ns with four ready chunks but raised it from 63.58 to 96.97 ns when all five fell back

## Cartographer explorer maps

The live profile attributed 4.07 s to a blocking chunk request in a 5.02 s window of explorer map work.
It did not identify the destination. We called the pack's cartographer trades with a villager at (8, 72, 8)
on fresh copies of the local world. The probe timed actual offers, excluding villager AI and trade selection

Minecraft checked three candidates for the first monument and 150 for the first mansion. In each case only
one needed a chunk at `STRUCTURE_STARTS`. Both trades skip known starts and claim the target. Reusing the
last location or skipping the reference update would change later offers. Lithium and C2ME still wait for
the selected chunk. Takt leaves Structurify and Moog's Structure Lib in the search path

In the monument-first baseline, 137 template migrations took 4,622 ms inside a 4,770 ms chunk request.
The mansion needed 309 migrations and 12,459 ms inside a 13,806 ms request. A separate mansion-first run
took 22.50 s for that offer. The order and first use of DataFixerUpper matter

One instrumented run per build, milliseconds. The final build started with the prepared archive and a fresh
world copy. The probe also copied template NBT to inspect changes and counted biome samples during drawing

| Offer | Before | Prepared | Chunk request after | Preview after |
|---|---:|---:|---:|---:|
| First monument | 5,753 | 985 | 712 | 199 |
| First mansion | 14,237 | 1,573 | 1,197 | 265 |
| Second monument | 461 | 269 | 45 | 207 |
| Second mansion | 1,304 | 567 | 219 | 328 |

All four destinations, reference counts and map pixel hashes matched. The first 16,384 monument samples
included 13,692 distinct uncached biome coordinates. The preview still accounts for most of the second
monument offer. We did not change biome lookup or the search radius

### Preparing pack templates at startup

`mixin.templateconversion` runs before world load. It hashes the active binary structure resources and asks
Minecraft's structure data fixer to upgrade older inputs. Current and future versions keep their original bytes.
The first local pass converted 9,681 of 12,023 distinct inputs in 176 s. Spark reported world statistics
timeouts while waiting for startup. The final startup check, including archive checksums, took 361 ms

The server stores one file at `cache/takt/structure-templates.zip` (89.7 MiB here). Its format, Minecraft
version, data version and sorted mod IDs and versions determine reuse. A change to any of these rebuilds the
archive. With the same versions, only new or changed content and damaged entries require conversion.
The server replaces the archive atomically after closing it. An unreadable cache falls back to normal loading

At lookup time Takt checks the actual pack bytes again. A new override after a reload takes effect immediately
and uses Minecraft's loader until prepared. Generated world files keep their normal priority. We compared
all 480 active Mansion and Monument Overhaul templates with direct Minecraft conversion, including the current
data version. Full NBT matched, including the order of 2,763,600 blocks

## Structure starts during spawning

Minecraft 26.3 checks the category in `ChunkGenerator.getMobsAt` before resolving starts. After the first matching
box or piece, the callback skips the predicate. `fillStartsForStructure` still requests `STRUCTURE_STARTS` for each
remaining reference of that structure. Other callers can consume every start, so a global early exit would be wrong

The transformed generator includes Moog's Structure Lib 4.1.1 and Carpet 26.3+v260915 spawn hooks. Lithium 0.26.6
and C2ME 0.4.2-alpha.0.126 leave the reference loop intact. Lithium checks four cached keys before entering
`getChunkBlocking`. A miss can still use a ready future. C2ME's `shortcutGetChunk` only applies off the server
thread. Takt's existing shortcut gets the references for the spawn chunk, which can differ from the start chunk

We checked 19,518 saved Overworld and 3,911 Nether chunks with reference data in the local test world.
Only mineshafts (32 chunks) and Nether fossils (86 chunks) had multiple starts of one structure in a chunk.
Neither had spawn overrides in the loaded registry

We sampled a 9 by 9 chunk grid at nine heights per site, using all mob categories. The centres were a fortress
(-296, 70, -136), an ancient city (856, -37, -1960) and trial chambers (8, 7, 8). Of 26,244 calls, 11,139
resolved a start and 6,575 matched. Each lookup had one reference. 10,991 pointed outside the spawn chunk.
Lithium missed 18 times and never entered `managedBlock`

Keep the loop unchanged. During a separate 1,200-tick sprint with three Carpet players at those sites,
177,518 calls to `getMobsAt` led to 75,634 single-reference lookups and 6,184 matches. Every start was in another
chunk. No read followed a match. Of 75,634 reads, 5,039 reached Lithium's `getChunkBlocking` and none reached
`managedBlock`. The instrumented reads took 7.08 ms total, at most 32.7 microseconds each. This loaded test
does not reproduce the long wait in the live profile

### Approaching an Ancient City

We approached two saved cities in fresh copies of the local world with view and simulation distance 3 and two
C2ME workers. Carpet players moved one chunk per second from (-247, -186) west at Y -40 and from (-267, -180)
south at Y -40. The second route crossed the first city's edge again. Coordinates below are chunks

At tick 112 in the baseline, a natural spawn query at (-253, -183) needed the start at (-261, -190). Its holder
was at `EMPTY`, ticket level 44. Lithium requested `STRUCTURE_STARTS` and got a pending future. The server spent
359.74 ms in `managedBlock`, including 358.70 ms parked. On the worker side the chunk read took 1.39 ms,
parsing took 0.68 ms and `SerializableChunkData.read` took 355.07 ms. These intervals overlap the server wait

The first city's 253 template lookups took 346.86 ms inside `StructureStart.loadStaticStart`. Restoring a saved
jigsaw piece only needs the template dimensions to rebuild its box. We added verified dimensions for the 159
active resources from Ancient City Overhaul 4, The Sift 2.0.7 and vanilla to `mixin.structurebounds`.
Unknown bytes, world overrides and nonstandard sources still use the full loader

One instrumented approach per build, elapsed milliseconds for the first natural spawn request at each crossing.
The exact spawn position varied within the edge chunks

| Start chunk | Visit | Before | Verified sizes |
|---|---|---:|---:|
| (-261, -190) | First | 360.43 | 20.53 |
| (-261, -190) | Reload | 5.26 | 11.19 |
| (-261, -166) | First | 51.01 | 11.11 |

All 830 piece boxes and three enclosing boxes matched in order across the three loads. The patched restores made
zero calls to `StructureTemplateManager.get`. Generating new terrain or placing the pieces can still require the
template blocks. These timings describe the local route. The live six-second spike has no per-structure trace

The return visit favoured the baseline, which already held the full templates. A separate trace measured 4.09 ms
in 253 calls to `Files.notExists` for 82 distinct template IDs during the 8.21 ms start restore. Takt checks for a
world override even when it knows the resource hash

### World overrides during piece loading

For starts with multiple pieces, Takt checks the common directory on the first verified lookup. If
`generated/minecraft/structure/ancient_city` is missing, sibling pieces can skip path construction and file
checks. An existing or inaccessible directory keeps the exact file check. The template repository still wins
and Takt still verifies the active pack's bytes

The directory result belongs to one synchronous `PiecesContainer.load`. Changing the namespace, top-level
folder or template manager requires a fresh check. Saving a template, removing a repository entry or reloading
resources invalidates the result. If an external process creates a missing directory during a load, the next
load sees it without a pack reload

We repeated the two approaches once per build with verified sizes enabled in both. The table shows elapsed
milliseconds on the worker for file checks and start restoration, then on the server for the enclosing
`getChunk` call in `fillStartsForStructure`. The intervals overlap

| Start chunk | Visit | Checks before / after | File checks | Start restore | Chunk request |
|---|---|---:|---:|---:|---:|
| (-261, -190) | First | 253 / 1 | 4.436 / 0.066 | 14.97 / 6.77 | 21.34 / 12.06 |
| (-261, -190) | Reload | 253 / 1 | 4.881 / 0.099 | 9.89 / 2.06 | 20.53 / 6.28 |
| (-261, -166) | First | 242 / 1 | 2.851 / 0.080 | 6.71 / 2.69 | 8.53 / 4.91 |

Piece counts and ordered bounding box hashes matched across all three loads (283, 283 and 264 pieces).
The short comparison isolates the number of skipped checks. Worker scheduling and other chunk work can
also affect the request times

On a separate full-pack route we wrote `medium_ruin_1` as a world override for `city_center_2` between
visits. The rotated centre changed from 41 x 31 x 18 to 13 x 5 x 8 without a reload. Removing the file
and running `/reload` restored the original dimensions and ordered hash for all 283 pieces. The empty
directory still existed, so Takt made one directory check and all 253 file checks

### Nether fortress edge

Moving east from Nether chunk (-30, -31) at Y 68 exposed the same wait at start (-16, -27). The first natural
spawn request from chunk X -24 took 109.26 ms, including 84.66 ms in six template lookups. We added the
T-curve hall, right curved stair bridge and first straight bridge from Nether Fortress Overhaul 3.2.1.
On the same route the request took 33.82 ms and none of the six lookups remained. Both runs started at
`EMPTY` with a pending future and produced identical bounds for all 2,103 pieces in order

We checked all 162 new entries against the full template loader in the local pack. GameTests restore rotated
pieces with stale saved boxes at negative coordinates and check that a replacement resource wins for the same ID

## Duplicate natural-spawn list lookups

Keep the current lookup. Repeating a position and category within one spawn attempt returned the same list.
Near a fortress, 303 of 1,265 override lookups repeated, compared with 2.9% of Nether biome lookups and 8.6%
in the Overworld. Estimated duplicate cost was 0.001 to 0.003 ms/tick in the Overworld and 0.009 to 0.010
in the Nether. Sampling one in 32 included probe overhead and only 13 timed fortress duplicates. It excluded
the cost of passing the result to validation

## Nether generation

The full pack generated 289 new chunks in 15.77 s with 1,043 ms of GC. Two C2ME workers accounted for 1,744
of 1,840 JFR execution samples. Palette reads, noise and structure work dominated. Template decoding appeared
in 91 samples and Lithostitched in 103. This baseline does not isolate the cost of either

## Structure template cache during exploration

Keep the existing cache and leave misses on C2ME workers. Six plains villages loaded the same 251 template IDs
once each with and without ModernFix 5.27.21-build.1. Both builds converted an older template on first placement
and again after resource reload. The second placement before reload used the cache

Four Carpet explorers in the full 26.3 pack triggered 379 loads and 267 conversions on fresh Nether terrain,
5 and 4 on a revisit, then 84 and 77 on fresh terrain with a warm cache. No successful load or conversion
repeated an ID. One lookup failed. The revisit still generated 148 chunks. The fresh routes differed in terrain
and template mix, so the timings cannot isolate the cache's effect on ticks or CPU

Minecraft rejected the Jigsaw replacement `minecraft:chisled_polished_blackstone` in Dungeons and Taverns 6.2.0
at `data/nova_structures/structure/hamlet/trialspawner_magma_cube.nbt`
