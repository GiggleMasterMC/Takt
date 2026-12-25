# Entity ticking

[Documentation index](../README.md)

## Code paths

- **Walk both block-contact boxes directly**

  Three JVMs, item sweeps 102.27 to 84.54 ns, player sweeps 255.49 to 239.02 ns, both saving 48 B/call. GameTests cover
  2,056 Vanilla traces and water/lava visit order

  Shipped. Compare moving items in the full pack and watch for overlapping collision patches

- **Smaller moving-contact set**

  Three paired JVMs, compact sweeps 93.79 to 82.50 ns and 128 B/item call saved. Player and long sweep allocation held
  steady. Reference traces and 100,000 boundary cases matched

  Broad trial archived after mixed player sweeps slowed 13%. See
  [the current two-cell guard](#contact-sets-after-the-direct-path)

- **Ten-slot movement queue**

  Saves 360 B per ordinary entity with compressed references. At 100 records growth allocated 840 B versus 448 B, both
  retaining 424 B. Tests cover growth, order, folding, block effects and teleport

  Initial pack tick tails disagreed. See [occupancy and paired runs](#movement-queue-occupancy)

- **Direct ready-chunk reads for Ichor**

  Fluid, cauldron and chunk-edge GameTests passed. Chunk reuse saved 5 to 11 ns with two dry voxels. Both paths
  allocated 72 B/call

  Both archived. Full-pack direct reads raised CPU and allocation despite slightly better tails. Revisit if the scan
  takes more tick time

- **Shared empty mob sight sets**

  Saved 400 B before the first result and 200 B with only visible results. Cache hit timings overlapped

  Keep Vanilla's sets. Revisit if heap profiles show many unused sets

- **Folded sine table with Vanilla indexing**

  All 65,536 entries matched bit for bit with a special half-turn value. Both functions matched on 2,097,152 more angles
  plus numeric edge cases. Across three JVMs, array size fell from 256 KiB to about 64 KiB. Median lookup rose from 0.61
  to 1.07 ns nearby and 0.58 to 4.69 ns at random

  Archived. The published 26.3 Lithium JAR ships a compact table

- **Boolean clip check for one fluid box**

  Matched Vanilla on 423,328 cases, including extreme coordinates, degenerate boxes and epsilon boundaries. Crossing
  cost fell from 12.16 to 6.95 ns and 64 to 0 B/call across three JVMs. Vanilla water recorded 9 of 482 execution
  samples and 34 of 5,597 MiB of sampled allocation weight under `collidedWithFluid`

  Prototype only. Profile sustained fluid collision cost before adding a runtime path

See [item transport](item-transport.md) for the resting, moving and merging drop trials

## Archived contact sets on Vanilla

Minecraft 26.3, Fabric loader, Takt and the probe. Every 360-tick water run kept 2,304 moving entities and counted
55,296 channel passes

Allocations are process-wide

| Variant          | p95 / p99 MSPT | CPU ms/tick | Allocated MB/tick | GC pauses / time | Heap after GC |
| ---------------- | -------------: | ----------: | ----------------: | ---------------: | ------------: |
| Stock            |  17.70 / 28.81 |       17.53 |             12.19 |      3 / 74.4 ms |       156 MiB |
| Compact          |  17.21 / 33.72 |       16.78 |             11.36 |     4 / 101.5 ms |       156 MiB |
| Short boxes only |  17.22 / 35.09 |       17.66 |             11.38 |      4 / 96.1 ms |       156 MiB |

Both variants stay archived after higher water p99 and GC pause time. With 320 chickens, p99 was 5.71 ms stock, 7.03 ms
compact and 5.83 ms with the short-box guard

## Direct geometry and a bit mask

Both prototypes matched 2,056 existing and 160,000 generated Vanilla traces, including steps and early exits. Geometry
rules out intermediate hits and excludes start bounds from the destination visit. The mask stores up to eight local
cells in the Vanilla sweep

| Three fresh JVMs       |            Stock |  Direct geometry |   Local bit mask |
| ---------------------- | ---------------: | ---------------: | ---------------: |
| Water-like item sweeps | 71.26 ns / 591 B | 45.36 ns / 157 B | 67.36 ns / 295 B |
| Player sweeps          |        150.96 ns |        150.00 ns |        165.79 ns |

Vanilla water medians (p99 / allocation) were 35.11 ms / 12.15 MB/tick stock, 19.29 ms / 10.53 MB/tick for geometry and
19.82 ms / 10.27 MB/tick for the mask. All 2,304 drops stayed moving, with 55,296 or 56,160 passes (about 1.6% apart).
The player cost favors geometry

A shared endpoint loop saved 1.41 MB/tick in two 400-tick water runs with 61,632 or 62,208 passes. CPU rose from 15.12
to 16.31 ms/tick and median p99 from 21.02 to 25.50 ms. The shared loop remains archived

## Separate direct path

Minecraft 26.3, 180 warm-up and 720 sampled ticks per run. Each variant ran twice with 2,304 resting drops, four times
with 2,304 moving drops and twice with 320 chickens. Every water run included recycling commands and exactly 110,592
passes

Allocations are process-wide

| Workload      | Variant | p95 / p99 MSPT | CPU ms/tick | Allocated MB/tick | GC pauses / time |
| ------------- | ------- | -------------: | ----------: | ----------------: | ---------------: |
| Resting drops | Stock   |    8.09 / 9.71 |        8.51 |              4.02 |      3 / 99.8 ms |
| Resting drops | Direct  |    7.39 / 9.85 |        7.80 |              4.01 |     3 / 109.9 ms |
| Moving drops  | Stock   |  14.44 / 23.16 |       14.85 |             11.85 |     7 / 153.5 ms |
| Moving drops  | Direct  |  14.21 / 23.47 |       14.40 |             10.52 |   6.5 / 144.0 ms |
| Flock         | Stock   |    4.45 / 5.51 |        5.18 |              2.03 |      1 / 51.8 ms |
| Flock         | Direct  |   5.71 / 16.44 |        5.96 |              2.03 |      1 / 56.9 ms |

Water allocation fell in every pair. Tick tails varied. In one pair, the longest resting and moving ticks coincided on
separate cores before GC. Direct flock p99 was 5.69 and 27.18 ms. The latter coincided with up to 91% host CPU and under
2% JVM CPU. See the [flock countercheck](#contact-set-and-queue-together)

## Contact sets after the direct path

Separate occupancy probes counted 233,400 stationary contacts and zero moving sets with 2,304 resting drops. Water used
the direct path 261,943 times and the set 153,779 times, always with two distinct cells. The two-entry `LongOpenHashSet`
guard applies to boxes under half a block tall spanning at most two swept cells

Full-pack JFR found contact hooks in 16 of 332 resting and 139 of 1,090 water server-thread samples, including Minecraft
work called by the hooks. Water allocation samples included fallback hash sets, their arrays and visitor bounding boxes

The `LongArraySet` trial cut isolated set allocation from 104 B to 56 B. The pack ran both launch orders on three fixed
cores, two 700-tick windows per launch and 2,304 drops per workload. The honey sorter always sent seven items to the
receiver and zero to the other hoppers. A GameTest covers order, steps and cancellation across signed chunk borders and
the zero packed position

Keep the hash set. Server-thread water allocation was 10.85 to 10.87 MB/tick with the hash set and 11.02 to 11.09
MB/tick with the array set. Water p95 moved from a combined early range of 23.95 to 37.29 ms to 11.15 to 12.13 ms for
control and 12.05 to 12.56 ms for candidate in the late pair. Dry Nether median p95 was 7.92 versus 11.77 ms over four
windows per build, with large launch variation. The source of the extra allocation is unresolved

## Movement queue occupancy

Vanilla occupancy peaked at zero for 2,304 resting drops and one for 2,304 moving drops, 320 chickens on their first
fall and five Carpet players in a separate fixture

Stock used 101 backing slots. The smaller queue grew from 11 to 24, 50 and 102 under forced load. With compressed
references and 8-byte alignment, ordinary retained arrays fell from 424 B to 64 B, saving 810 KiB for 2,304 entities
before growth. Separate tests covered fold order at 100 records, drain order, tail removal and teleport

## Contact set and queue together

All four variants used the direct math path and Vanilla data structures. Runs used the same fixtures in forward and
reverse order

Allocations are process-wide. GC time is the sum of all pauses

| Workload      | Variant             | p95 / p99 MSPT | CPU ms/tick | Allocated MB/tick | GC pauses / time |
| ------------- | ------------------- | -------------: | ----------: | ----------------: | ---------------: |
| Resting drops | Original capacities |   8.58 / 10.07 |        8.94 |              4.00 |     3 / 124.5 ms |
| Resting drops | Queue only          |    7.90 / 9.58 |        8.93 |              3.94 |       3 / 106 ms |
| Resting drops | Contact only        |   8.73 / 10.55 |        9.28 |              3.94 |     3 / 106.5 ms |
| Resting drops | Both                |    7.61 / 9.21 |        8.18 |              4.03 |     3 / 105.5 ms |
| Moving drops  | Original capacities |  15.46 / 23.46 |       15.58 |             10.31 |       7 / 156 ms |
| Moving drops  | Queue only          |  13.46 / 15.97 |       13.90 |             10.21 |     6.5 / 147 ms |
| Moving drops  | Contact only        |  13.80 / 18.16 |       15.69 |              9.73 |       6 / 137 ms |
| Moving drops  | Both                |  13.39 / 16.28 |       13.49 |              9.75 |     6 / 134.5 ms |

Each run kept 2,304 drops. Water counted 110,592 passes per run. The combination allocated less than control in both
orders and traded places with contact-only. GC overlapped seven of the eight p99-rank ticks per control run and six per
combined run. At rest the combination reduced CPU with similar allocation. The queue saves retained arrays, and the
contact set saves temporary allocation only when used. Neither workload showed a repeatable penalty from combining them

The 320-chicken countercheck ran twice per variant for 480 measured ticks. Stock, math alone and all changes had median
p95/p99 of 3.67/4.81, 3.60/4.84 and 3.64/4.36 ms, and process CPU of 5.11, 5.29 and 5.78 ms/tick. Both combined runs
used more CPU, with uneven host load and too few changed-method samples to attribute it. The original JFR spike
coincided with 91% host CPU, 1.4% JVM CPU and a park oversleep of about 47 ms. A separate 62 ms GC pause followed

With 720 warm-up and 600 measured ticks in both orders, all 320 chickens remained and the runs ended before the first
possible egg. Combined versus control medians were 4.21 versus 5.12 ms p99, 2.99 versus 3.15 ms/tick server-thread CPU
and 4.24 versus 4.48 ms/tick process CPU. The lead switched by launch order, leaving no repeatable CPU increase or
speedup estimate

## First face time at a voxel boundary

`VoxelCrossing` uses time zero for an undefined first-face time at a finite corner and preserves ordinary finite times
and non-crossing axes. GameTests check these values and Vanilla visit order. Frequency in normal play is unknown

## Per-entity visited blocks

Vanilla probes counted keys before each clear of the set retained by the entity. Peaks were zero for 2,304 resting
drops, two for 2,304 moving drops and one for 320 chickens. Four initial entries shrink the `LongOpenHashSet` backing
array from 33 to nine long slots (192 B/entity) before growth with Java 25 and bundled Fastutil. Separate parity checks
matched 169,984 visit decisions and 10,000 clears, including repeated keys, zero and growth

Allocations are process-wide

| Workload      | Variant     | p95 / p99 MSPT | Process CPU ms/tick | Allocated MB/tick |
| ------------- | ----------- | -------------: | ------------------: | ----------------: |
| Resting drops | Current     |   9.80 / 12.16 |               10.35 |              3.87 |
| Resting drops | Smaller set |   8.63 / 10.63 |               10.12 |              3.97 |
| Moving drops  | Current     |  18.01 / 24.38 |               16.70 |              9.89 |
| Moving drops  | Smaller set |  18.16 / 27.77 |               17.56 |             10.03 |

Timing builds ran separately from occupancy probes, with 480 measured ticks in both orders and 73,728 moving passes
apiece. A 720-tick water repeat raised median p95/p99 from 14.46/16.96 to 17.11/25.18 ms and CPU from 15.27 to 16.25
ms/tick. Pairs disagreed and one candidate counted 864 extra passes (about 0.8%). The mixed pack matched action counts
in both orders. Its p95/p99 rose from 10.97/13.80 to 11.90/15.27 ms, CPU fell from 33.66 to 31.86 ms/tick and allocation
rose from 3.45 to 3.73 MB/tick

Archived the four-entry candidate and occupancy probe after median tail latency rose in water and the mixed pack.
Revisit if visited-block sets take up a measurable share of heap across more entity types

## Empty mob sensor queries

The local 26.3 modpack ran three Nether pens with 24 villagers, 24 piglins and 24 allays. Each 480-tick window recorded
1,728 calls per sensor. Carpet spectators and no drops supplied the empty control. Nearby creative players and drops
supplied the occupied control. The mixed window populated only the villager pen

Time and allocation cover both sensors after empty queries

| Window   | Empty item calls | Empty player calls | Time ms/tick | B/tick |
| -------- | ---------------: | -----------------: | -----------: | -----: |
| Quiet    |    1,728 / 1,728 |      1,728 / 1,728 |      0.01060 |  3,773 |
| Occupied |        0 / 1,728 |          0 / 1,728 |            0 |      0 |
| Mixed    |    1,152 / 1,728 |      1,152 / 1,728 |      0.00337 |  2,515 |

Empty item calls allocated a median of 408 B after the query at the sort hook. Empty player calls allocated 640 B after
updating `NEAREST_PLAYERS`. Both totals include memory clears and probe overhead. Keep both sensors as is. With more
active mobs, time the work an early return would skip

## Next tests

Check retained heap and queue growth before changing capacity. The four-entry set saved 192 B per entity and raised
p99 in water and mixed play. Repeat both controls if the heap profile shows many retained sets or a different mix of
fallback sweeps

- **Reuse block-contact geometry**

  Measure reuse of floored endpoint bounds in the two-cell fallback and a separate one-block horizontal rejection in
  `VoxelCrossing`. Check exact boundaries and visitor aborts, resting and moving items, and mobs with larger boxes. Keep
  the existing traversal loops separate

- **Single-box fluid collision**

  Low priority. `Entity.collidedWithFluid` was 3,890 ms inclusive (~0.207% of the same sampled wall time), with 1,130 ms
  in ray math and 30 ms in `List.of`. Dry-item allocations did not show up in the profile. Revisit only if broader JFR
  sampling shows avoidable allocation or traversal cost. Compare flow, box order and boundary cases

- **Entity air supply**

  Low priority. Confirm with JFR whether the ordinary air value still gets boxed after warmup. Any reuse has to preserve
  drowning, water breathing and entity data synchronization

- **Naturalist despawn settings**

  Investigate `NaturalistConfig.mobName` string allocation with enough Naturalist mobs. If the lookup is costly, reuse
  immutable type names and retain live settings reads and alias and spawn-filter behavior.
  [Naturalist](https://modrinth.com/mod/naturalist)
