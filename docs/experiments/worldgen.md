# World generation and spawning

[Documentation index](../README.md) · [Piglin Donjon benchmark](../benchmarks/piglin-donjon.md)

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
