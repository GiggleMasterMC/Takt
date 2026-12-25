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
