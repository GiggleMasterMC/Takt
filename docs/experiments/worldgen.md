# World generation and spawning

[Documentation index](../README.md)

See the [Piglin Donjon benchmark](../benchmarks/piglin-donjon.md) for the structure index comparison

## Saved Nether fortress chunks

We toggled `mixin.structurebounds` on copies of the same Nether region with the full pack and C2ME.
Chunky processed the same circle in both runs. The audit recorded 749 loaded chunks, zero newly generated
chunks and identical geometry for all 2,815 fortress pieces, including their junctions

| Run | Patch | Template loads | Conversions | Allocated GB | Max (ms) |
| --- | ----- | -------------: | ----------: | -----------: | -------: |
| 1   | Off   |            129 |         114 |        16.92 |   132.03 |
| 2   | On    |             90 |          75 |        12.72 |   207.53 |

The patch avoided 39 template loads and conversions. Allocation covers the chunk audit window across JVM
threads. The higher maximum prompted a second check in reverse order with JFR and a 7,200-tick warm-up

| Run | Patch | Template loads | Conversions | Allocated GB | Audit max (ms) |
| --- | ----- | -------------: | ----------: | -----------: | -------------: |
| 3   | On    |              9 |           0 |        12.75 |          23.87 |
| 4   | Off   |             11 |           0 |        17.24 |          65.80 |

The warm-up populated the template cache. The 2,400-tick sprint ended before Chunky finished in both runs.
The audit continued to completion. The sprint maxima were 12.12 ms on and 65.80 ms off. JFR showed no
server-thread sample, wait or GC pause at the 65.80 ms peak. The first pair had no JFR, so the 207.53 ms
peak remains unexplained. Keep the patch for the verified geometry and lower allocations

### Cold load with path and wait tracing

We repeated the saved-region test in B/A then A/B order with a fresh JVM and world copy each time.
Only `mixin.structurebounds` changed. We started the audit before Chunky requested the chunks and stopped it
after completion. All four runs loaded 749 chunks, generated none and matched the hash of all 2,815 pieces

| Run | Patch | File checks | Unique files | Directory checks | File ms | Directory ms | Max tick ms |
| --- | ----- | ----------: | -----------: | ---------------: | ------: | -----------: | ----------: |
| 1   | On    |         145 |           39 |               90 |    3.72 |         6.28 |      135.36 |
| 2   | Off   |           0 |            0 |              129 |       0 |        11.60 |      111.22 |
| 3   | Off   |           0 |            0 |              129 |       0 |         8.44 |      134.56 |
| 4   | On    |         145 |           39 |               90 |    3.42 |         8.94 |      116.22 |

File checks count `Files.notExists` for generated template overrides. The most frequent path was checked 30 times.
All 145 calls ran on one C2ME worker. The 106 repeats cost at most the total shown above. The control checked
the generated directory with `Files.isDirectory` for each template load. The directory was absent in this fixture

No server-thread chunk wait entered `managedBlock` in the audit window. JFR recorded a 3.49 ms park in C2ME's
save codec in the third run. The first run had 67.65 ms of monitor contention in `Chunky.GenerationTask.update`.
The other runs did not repeat that wait. The peak changed direction across pairs

Keep the per-path check. A cached absence could hide a new generated template. Even eliminating every check
would save less than 4 ms of worker time over the full load. Both patched runs still avoided 39 template loads

### Carpet approach without Chunky

The full modpack ran at 20 TPS with view and simulation distance four. A single Carpet spectator moved west
one block every three ticks along a fixed route from (-39.5, 65, 80.5) to (-151.5, 65, 80.5). The test used
fresh copies of the saved Nether region, in A/B then B/A order. Chunky was installed and idle

All four 480-tick runs matched the player positions and the 91 loaded chunk coordinates. Of those chunks,
32 were new at the edge of the region. The saved fortress at chunk (-10, 5) was cold at the start. All
2,815 pieces matched the geometry hash. The player received the fortress advancement in each run

| Run | Patch | Load tick ms | Entry max ms | p99 ms | Max ms | Longest tick gap ms |
| --- | ----- | -----------: | -----------: | -----: | -----: | ------------------: |
| 1   | Off   |        12.00 |         7.01 |  10.17 |  12.73 |               58.80 |
| 2   | On    |         9.68 |         7.43 |   6.01 |   9.70 |              118.19 |
| 3   | On    |         9.60 |         6.36 |  13.01 |  32.04 |              190.17 |
| 4   | Off   |         8.88 |         4.33 |   8.46 |  11.74 |               85.60 |

The fortress chunk loaded at offset 44, when the player was still at X = -48.5. Thirteen chunks arrived in
that tick. The player's first tick inside the chunk was at offset 332. Entry max covers five ticks on either
side of that crossing. Tick times come from the benchmark probe. The chunk audit also includes older ring
entries, so its reported maximum is unsuitable for this route

JFR sampled player ticket updates in three of the four load ticks. The fourth sampled the route function.
There were no synchronous chunk waits in the audit window. The patch checked 19 generated paths 100 times
per run, taking 3.42 and 2.64 ms in total on background threads

The largest interval between tick starts came later at offset 265. The server requested a 38.98 ms park in
`MinecraftServer.waitUntilNextTick` and returned after 188.88 ms. The tick itself took 1.14 ms. No GC pause
overlapped the interval. JFR did not establish why the park lasted so long. The second and fourth runs had
GC pauses between ticks at offset 101. The evidence leaves the effect of the patch on these gaps open

### Tick start intervals

The runner now reports 479 start-to-start intervals per 480 ticks. Two more local runs used fresh JVMs,
the same modpack and the same route. The first attempt with the patch off checked the spawn chunk before it
was ready. The retry allowed six more seconds before checking that the spawn chunk was loaded and the
fortress was still cold. All six completed runs matched positions, chunk coordinates and geometry

| Patch | p99 gap ms | Max gap ms | Tick work ms | Offset | GC pause ms |
| ----- | ---------: | ---------: | -----------: | -----: | ----------: |
| On    |      51.63 |     120.34 |         1.21 |    102 |       69.85 |
| Off   |      51.44 |      78.71 |         1.17 |    101 |       44.03 |

Both peaks overlapped GC pauses. Across all six runs, four intervals reached 100 ms. Three overlapped GC.
The 190.17 ms gap occurred once, at X = -121.5, 67 ticks before entry. No chunk arrived in that tick.
The server thread returned from its timed park 149.90 ms later than requested. JFR sampled a C2ME worker
during the wait. The chunk audit recorded zero synchronous chunk waits. To identify the cause of the late
return, correlate the next occurrence with OS thread scheduling and wake-up events

## Code paths

- **Broader ready-chunk shortcut for spawning**

  C2ME five-chunk test, 62.23 to 52.39 ns with four ready chunks, 63.58 to 96.97 ns with all fallback. Both
  structure-piece loops allocated 0 B

  Keep the narrow shortcut. Measure hit rates if structure lookups become expensive

- **Structure-piece Y sorting and chunk bounds checks**

  With 14,867 Donjon pieces, sorting raised random queries from 61 to 170 ns and 83 to 229 ns in two JVMs. Early exit
  took 194 ns versus 67 ns across three JVMs. Sorting used about 98 KB temporary memory per index. Unsigned and bitwise
  bounds timings overlapped. Results matched linear search

  Keep the current order and bounds checks. Sorting helped some mostly-miss synthetic buckets of 16 pieces, but
  increased box checks in Donjon

## Natural spawning in the full modpack

We repeated the [full pack sprint](../benchmarks/full-pack.md#longer-warm-up-and-thread-cpu) with `mixin.spawning` off
and on, first on the original build and then after the refactor. Both builds used the same saved world, 152 mod JARs,
five Carpet players and the same tick probe. Each JVM ran 7,200 warm-up ticks followed by 2,400 measured ticks. Gameplay
rules were off. TPS uses measured ticks divided by elapsed seconds. CPU times are per tick, with C2 read from Windows
thread counters

| Build    | Order | Spawning patch |    TPS | p99 / max (ms) | Process CPU | Server CPU | C2 CPU | JVM MB/tick |
| -------- | ----: | -------------- | -----: | -------------: | ----------: | ---------: | -----: | ----------: |
| Original |     1 | Off            | 385.50 |   4.41 / 13.23 |       3.346 |      2.493 |  0.566 |       2.360 |
| Original |     2 | On             | 416.45 |   3.97 / 11.41 |       3.034 |      2.298 |  0.508 |       2.160 |
| Original |     3 | On             | 418.00 |   4.07 / 23.10 |       3.268 |      2.292 |  0.664 |       2.171 |
| Original |     4 | Off            | 396.10 |   4.27 / 17.10 |       3.717 |      2.396 |  0.710 |       2.320 |
| Refactor |     1 | Off            | 382.92 |   4.37 / 14.41 |       3.288 |      2.572 |  0.410 |       2.503 |
| Refactor |     2 | On             | 428.36 |   3.88 / 12.47 |       3.105 |      2.279 |  0.508 |       2.177 |
| Refactor |     3 | On             | 414.91 |   4.21 / 17.53 |       3.509 |      2.344 |  0.553 |       2.157 |
| Refactor |     4 | Off            | 396.06 |   4.25 / 12.18 |       3.353 |      2.461 |  0.469 |       2.343 |

Each walker reached 27 waypoints. Every run had 241 harvests and 241 placements. Husk kills in run order were 60, 60,
60, 58 before and 59, 57, 57, 57 after

The patch raised mean throughput by 6.8% before and 8.3% after. Server thread CPU and allocation fell in all four pairs.
With the patch active, throughput changed from 417.2 to 421.6 TPS across builds. The first run improved and the second
slowed down. The refactor reuses the offset array as write cursors while building the index. The mixed workload had no
samples in the index, so it gives no estimate of the effect on large structures

JFR sampled `getChunkBlocking` under `getAllStructuresAt` in the controls. With the patch on, samples reached
`getChunkNow`. All eight longest ticks overlapped GC pauses. In the refactored build the longest active tick took 17.53
ms and overlapped a 13.33 ms pause

## Nether generation

Full pack baseline for cold and warm runs on the same target chunks. The run generated 289 new chunks in 15.77 s (18.32
chunks/s) with 19 GC pauses totaling 1,043 ms. Two C2ME workers accounted for 1,744 of 1,840 JFR execution samples.
Palette reads, noise and structure work dominated, including 91 samples with template decoding and 103 with
Lithostitched

## Structure template cache during exploration

Two fresh Minecraft 26.3 worlds loaded the same six naturally generated plains villages at normal tick rate and ordinary
heap usage. Takt diagnostics alone took 424 ticks, and adding ModernFix 5.27.21-build.1 with its default cache took 435.
Both loaded 251 matching template IDs once each, with zero conversions or resource reloads

An older template placed twice and again after resource reload yielded two loads and conversions on each build. The
second placement used the cache and the post-reload placement read the old file. Revisit if a longer live capture finds
repeat loads without reload or explicit removal

The full 26.3 modpack then ran four Carpet explorers through 36 Nether moves per 720-tick window. Takt timed template
cache misses, including resource lookup, reading and conversion. The repeat route still completed 148 new chunks. The
last route used fresh terrain and the same running template cache

Loads and conversions count template operations across the route

| Route                        | New chunks | Loads / conversions | p95 / p99 MSPT | CPU ms/tick | GC count / ms |
| ---------------------------- | ---------: | ------------------: | -------------: | ----------: | ------------: |
| Fresh chunks                 |      1,636 |           379 / 267 |    8.0 / 121.5 |       124.7 |      16 / 585 |
| Revisit                      |        148 |               5 / 4 |     4.3 / 16.9 |        26.3 |        1 / 42 |
| Fresh chunks with warm cache |      1,749 |             84 / 77 |     3.9 / 17.0 |        97.9 |       9 / 267 |

No successful load or conversion repeated an ID across the windows. The first window also had one unsuccessful lookup.
All timed misses ran on C2ME workers. The two fresh routes differed in terrain and template mix, so we can't isolate the
cache's effect on tick time or CPU. Keep the work on those workers. Profile first-load conversion separately if it stays
hot

Dungeons and Taverns 6.2.0 contains an invalid `minecraft:chisled_polished_blackstone` Jigsaw replacement in
`data/nova_structures/structure/hamlet/trialspawner_magma_cube.nbt`. Minecraft reported the rejected state on the second
fresh route

## Duplicate natural-spawn list lookups

Minecraft 26.3 with one Carpet player in the Overworld and near a generated Nether fortress, in both orders. Each
location ran 2,400 measured sprint ticks per run, clearing nearby mobs every 240 ticks. Duplicates repeated the position
and category within one spawn attempt and always returned the same list instance

| Lookup result                  | Lookups over both runs | Duplicates | Share |
| ------------------------------ | ---------------------: | ---------: | ----: |
| Overworld biome                |                398,466 |     34,076 |  8.6% |
| Nether biome near the fortress |              1,535,534 |     44,146 |  2.9% |
| Fortress spawn override        |                  1,265 |        303 | 24.0% |

Sampling one in 32 lookups put duplicate costs at 0.001 to 0.003 ms/tick in the Overworld and 0.009 to 0.010 ms/tick in
the Nether, including 13 timed fortress duplicates. Estimates include probe overhead and exclude passing the result into
validation. Keep the current path unless duplicates take more tick time in the full pack

## Next tests

- **Natural-spawn structure lookup**

  Count entity-ticking, cached and fallback chunk lookups with VMP's local mob caps and ModernFix's cached
  structure-reference view in place. The broader shortcut slowed the all-fallback case. Keep primitive
  `StructureManager` iterator and packed-coordinate ideas behind that profiling because the prior comparison showed no
  clear win.
  Check `MixinSpawnDensityCapperDensityCap` in VMP and `ChunkAccessMixin` in ModernFix

- **Chunk delivery and generation**

  In the pack comparison, separate routes through already-saved chunks from routes that generate fresh terrain. Compare
  one, two and three C2ME workers with worldgen and simulation distance fixed. Record time until chunks are visible,
  queue growth, save and generation timing, and MSPT p95/p99. C2ME supplies the executor ScalableLux uses in this setup,
  so measure both together.
  Check `NoTickSystem` and `MixinSchedulingUtil` in C2ME

- **Structure template decoding**

  In the [full-pack exploration](#structure-template-cache-during-exploration), template misses
  already ran on C2ME workers and IDs did not repeat. Profile first-load conversion separately before testing
  preconverted templates with matching generation output

For a known consumer, prepare immutable template data on a worker. Publish through the cache owner for the active
resource generation. Compare fixed-seed chunks and test reloads
