# Server workloads

[Documentation index](../README.md) · [Full-pack benchmark](../benchmarks/full-pack.md)

## Portal creation on loaded chunks

Keep `mixin.portals`. Reusing the current chunk cut combined `getChunk` and `getChunkNow` requests by about 98%
across four Overworld platforms. Each search touched nine chunks. Corner, axis, size and frame hash matched on
both axes once the whole search area was loaded. Two sites in the first control failed to clear at unloaded
positions and the portals landed one block away. The counts tell us little about elapsed time

Keep the two coordinate comparisons. At 97% cache hits they took 1.24 ns per check, a packed key took 1.11 ns
and XOR/OR took 0.97 ns. All three matched hit counts and allocated 0 B. The largest difference was 0.27 ns

## Nearest selector with one result

Keep vanilla ordering. In 10,658 calls during Nether exploration and with active Incendium ghastlings, at most
one candidate passed the predicates. None reached the sorter. Only the calibration sorted 128 tagged armor stands
each tick, at 0.0197 ms/tick. The same stand won all 480 times. This excludes collection and predicate costs

## Incendium frozen-score lookup

Skip the Chilling Blade scan when no holder has a positive `in.frozen` score. The clock ran once per dimension
per tick, including the Sift. All 1,920 calls per window started empty. With 1,200 cows, selector time including
the guard fell from 139.0 to 0.45 µs/tick in A/B and from 151.7 to 0.61 µs/tick in B/A. A single JVM reproduced
the reduction. Process CPU rose in both original pairs and p99 varied. A server-wide gain remains unproven

The selector still found targets in the Nether and Overworld. Tests covered a missing and recreated objective,
a positive write after an empty result, removal of a positive holder, packed score loading and reset.
Scoreboard holders can outlive loaded entities

## Mixed workloads

Keep the current movement queue and Ichor lookup. Both alternatives raised p99 in the stripped pack and lowered
it in the full pack. Direct Ichor reads raised full-pack CPU and allocation. The smaller queue always ran second
in the stripped pack. The full pack rotated the order. Route arrivals, kills, harvests and placements matched
within each pack across three runs per variant

| Variant                | Stripped p99 MSPT | Full p99 MSPT | Full CPU ms/tick | Full MB/tick |
| ---------------------- | ----------------: | ------------: | ---------------: | -----------: |
| Control                |             13.50 |         14.45 |            19.45 |         3.23 |
| Smaller movement queue |             16.48 |         12.50 |            18.54 |         3.25 |
| Direct Ichor lookup    |             16.11 |         13.53 |            21.15 |         3.29 |

## Fabrolia on the modded 26.3 stack

[Fabrolia 3.2.6 alpha](https://github.com/DUzzL/fabrolia/releases/tag/f_3.2.6) failed to start with this pack.
LibJF 26.3.2 loads `Object2LongOpenHashMap` before `FastUtilSynchronizeMixin` can apply. Lithium 0.26.6 lacks
the `lithium$getTickWrapper` signature expected by the hopper sleeping mixin. Both test builds used LibJF 26.3.1
and [Lithium 0.26.2](https://github.com/DUzzL/fabrolia/blob/f_3.2.6/gradle.properties)

With six Carpet players, 3,072 drops and 144 cows on three cores, the control held 20 TPS. Two region workers
cut main-thread CPU but raised process CPU by 30% with one Nether island and 52% with three. Main-thread p95
fell from 9.63 to 3.68 MSPT in one island and rose from 9.02 to 13.25 across three. Final island snapshots showed
19.8 to 20 TPS. Neither layout tested throughput at saturation

Portals worked both ways once Disable Dimensions allowed the Nether. Only the receiver got the seven sorted items.
They survived datapack reload, `save-all flush` and restart. The Nether portal block survived restart and saved
force-load tickets registered as chunks became ready. Polymer reported missing chunk packet context on a region
worker. Carpet players cannot verify client rendering

## Combat timing

Buff Mobs turned some one-hit husks into 30 HP targets with 7 armor. Two needed 17 successful attacks
each and blocked the next summon. Fixing the UUID's low two bits to zero skipped the Overworld buff.
Leaving 40 ticks without summons before each window cleared the previous target

With five Carpet players and 30 kills per 1,200 ticks, moving the timer from tick 9 to 28 of each 40-tick
cycle shifted the slowest median phase from 12 to 32. The function took 0.34 and 0.30 ms. The peaks
followed at the next attack interval, 5.43 and 4.37 ms excluding GC. JFR sampled attacks, spawning and
inventory checks. Changing the timer alone moved the peak

## Inventory checks after a hit

Sword wear triggers a slot update. Of 4,368 active criteria, 4,334 checked a single item and none of
those matched the sword. Component predicates can depend on durability. Keep slot counting and trigger
entry intact. A separate map changed iteration order, so the filter follows the original listener map

Cauldron Concrete Powder revoked its advancement immediately after every grant. Rebuilding the filter
on each change raised the trigger median from 0.640 to 0.786 ms. Takt scans the full map after a change
and builds a subset only if the listeners stay stable. With fixed loot, all 248 grants matched in order

With the datapack checking the drop statistic once a second instead, we varied only `mixin.inventory`.
Each fresh JVM ran 1,200 warm-up ticks, 40 clearing ticks and 1,200 measured ticks. All runs matched on
30 kills, 60 inventory changes and the order of 56 fighter and 67 builder grants. Times are ms

| Filter | Trigger median | Hit median | Hit p95 |
| ------ | -------------: | ---------: | ------: |
| Off    |          0.540 |       5.53 |    8.01 |
| On     |          0.146 |       5.63 |   22.48 |
| On     |          0.148 |       6.08 |   13.36 |
| Off    |          0.570 |       5.80 |    9.42 |

Keep the filter opt-in. The trigger got cheaper but hit p95 rose both times. On the 39.70 ms hit the
trigger took 0.55 ms. More ticks without fighter inventory changes also exceeded 10 ms in both filtered runs
