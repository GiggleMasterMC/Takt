# Server workloads

[Documentation index](../README.md)

See the [full-pack benchmark](../benchmarks/full-pack.md) for the comparison with and without Takt

## Portal creation on loaded chunks

With the full pack and C2ME, we toggled `mixin.portals` on four Overworld platforms, alternating X and Z.
An initial control failed to clear two sites because Minecraft reported an unloaded position. Both portals
landed one block away from the candidate results. We repeated the checks with the whole search area force-loaded

All four runs of the portal search per setting agreed on the corner, axis, size and frame hash. The probe
counted requests to `getChunk` and `getChunkNow`. The latter checks only ready chunks

| Site | Off, getChunk | On, getChunk | On, getChunkNow |
| ---- | ------------: | -----------: | --------------: |
| 1    |       489,499 |        6,394 |           5,092 |
| 2    |       494,296 |        6,431 |           5,129 |
| 3    |       496,844 |        6,418 |           5,116 |
| 4    |       498,988 |        6,556 |           5,254 |

The control made no `getChunkNow` calls. Each search touched nine chunks. The combined request count fell
by about 98%. These are request counts from two fresh servers. The first call in each JVM included cold code

## Code paths

- **Packed and bitwise portal-cache chunk keys**

  Three JVMs with identical traces and 97% hits. Medians were 1.24 ns for two comparisons, 1.11 ns for a packed key and
  0.97 ns for XOR/OR. Hit counts matched and all allocated 0 B

  Keep the current check. The difference is a fraction of a millisecond over hundreds of thousands of reads

## Nearest selector with one result

The local 26.3 modpack ran three 480-tick Nether windows. The probe counted entries to `EntitySelector.sortAndLimit`
with vanilla nearest order and a limit of one, including shorthand selectors using the same order. Candidate counts were
taken after predicates. Timings cover only calls into the sorter

Hit counts show how many calls returned each number of candidates

| Window                                 | 0 hits | 1 hit | 2+ hits | Sort time ms/tick |
| -------------------------------------- | -----: | ----: | ------: | ----------------: |
| Three Carpet explorers                 |  2,319 |     0 |       0 |                 0 |
| Three initialized Incendium ghastlings |  6,899 | 1,440 |       0 |                 0 |
| Ghastlings plus dense calibration      |  6,787 | 1,440 |     480 |            0.0197 |

The 480 calibration sorts each received 128 tagged armor stands. The same stand won every time with a fixed origin. The
exploration and active Incendium windows had 10,658 calls and never reached the sorter. Keep vanilla ordering. The hit
histogram excludes collection and predicate costs. Next, count traversals an early precondition can skip

## Incendium frozen-score lookup

The local 26.3 modpack ran 480 ticks per window with four Carpet players and identical mob counts. The Chilling Blade
clock called the same selector once per dimension per tick, including the Sift. All 1,920 calls per window began with
zero positive `in.frozen` scores. The probe timed `EntitySelector.addEntities`, including the guard in B

The cow columns show selector time. Dense CPU is total process time in the 1,200-cow run

| Run         | 144 cows (µs/tick) | 1,200 cows (µs/tick) | Dense p95 / p99 MSPT | Dense CPU ms/tick |
| ----------- | -----------------: | -------------------: | -------------------: | ----------------: |
| A1 original |               35.0 |                139.0 |          7.10 / 9.17 |              9.54 |
| B1 guard    |               1.40 |                 0.45 |          7.34 / 9.55 |             17.42 |
| B2 guard    |               1.21 |                 0.61 |          7.10 / 8.79 |             15.66 |
| A2 original |               37.1 |                151.7 |          7.39 / 8.66 |             11.75 |

The positive-path checks covered a missing and recreated objective, a positive write after cached empty, loss of a
positive holder, packed score loading and reset. The original selector still reached targets in the Nether and
Overworld. The packaged data entries and Fabric metadata matched the control

The same JVM then ran four 300-tick windows with all 1,200 cows, toggling only whether the guard allowed vanilla
traversal. Selector time in A/B/B/A order was 163.9 / 0.52 / 0.49 / 105.9 µs per tick. The last two windows used 10.94
and 11.20 process CPU ms/tick respectively, with p99 of 7.87 and 7.08 MSPT. The first window still showed substantially
higher background work. Keep the guard for the measured lookup reduction, without attributing a whole-server tick gain
to it

## Stripped mixed workload

Minecraft 26.3, Java 25, three physical cores and 8 GiB maximum heap. Three 900-tick runs per variant matched 10
arrivals per route, 22 kills, 90 harvests and 90 placements. The queue variant always ran second

Allocations are process-wide

| Variant                | p95 / p99 MSPT | CPU ms/tick | Allocated MB/tick | GC count / time |
| ---------------------- | -------------: | ----------: | ----------------: | --------------: |
| Control                |  11.51 / 13.50 |       18.98 |              4.18 |       4 / 66 ms |
| Smaller movement queue |  12.26 / 16.48 |       19.67 |              4.33 |       6 / 81 ms |
| Direct Ichor lookup    |  12.94 / 16.11 |       19.17 |              4.14 |       2 / 54 ms |

Median post-GC heap was 1,026 MiB for control, 1,028 MiB for the queue and 1,033 MiB for Ichor, including samples just
outside the tick window

## Full mixed workload

Three 600-tick runs per variant, rotating run order. Counts matched seven arrivals per route, 15 kills, 60 harvests and
60 placements. JFR includes only the measured ticks

Allocations are process-wide

| Variant                | p95 / p99 MSPT | CPU ms/tick | Allocated MB/tick | GC count / time | Heap after GC |
| ---------------------- | -------------: | ----------: | ----------------: | --------------: | ------------: |
| Control                |  11.28 / 14.45 |       19.45 |              3.23 |       2 / 32 ms |       964 MiB |
| Smaller movement queue |  10.29 / 12.50 |       18.54 |              3.25 |       1 / 22 ms |       974 MiB |
| Direct Ichor lookup    |  10.65 / 13.53 |       21.15 |              3.29 |       1 / 22 ms |       978 MiB |

## Fabrolia on the modded 26.3 stack

Fabrolia 3.2.6 alpha needs different dependency versions to start this pack. LibJF 26.3.2 loads `Object2LongOpenHashMap`
before `FastUtilSynchronizeMixin` can apply. LibJF 26.3.1 clears that failure, then Lithium 0.26.6 fails because the
hopper sleeping mixin expects an older `lithium$getTickWrapper` signature.
[Fabrolia release](https://github.com/DUzzL/fabrolia/releases/tag/f_3.2.6) ·
[Tagged Lithium 0.26.2 dependency](https://github.com/DUzzL/fabrolia/blob/f_3.2.6/gradle.properties)

Both builds used LibJF 26.3.1, Lithium 0.26.2, the same saved world and Takt JAR, three physical cores and 8 GiB heap.
Six Carpet players loaded three pens with 3,072 drops and 144 cows. Pens shared one area or were 640 blocks apart,
forming one or three Nether islands on two Fabrolia region workers. Results are medians of two 400-tick windows per
layout at normal tick rate

CPU times are in ms/tick. Main refers to the main thread. Allocations are process-wide

| Layout      | Fabrolia | Main p95 MSPT | Main CPU | Process CPU | Allocated MB/tick |
| ----------- | -------- | ------------: | -------: | ----------: | ----------------: |
| Clustered   | Off      |          9.63 |     7.19 |       13.71 |              6.24 |
| Clustered   | On       |          3.68 |     2.46 |       17.87 |              7.57 |
| Distributed | Off      |          9.02 |     6.66 |       13.77 |              7.13 |
| Distributed | On       |         13.25 |     1.99 |       20.88 |              8.76 |

The global loop held 20 TPS. Final island snapshots were 20 TPS at 9.88 average MSPT clustered and 19.8 to 20 TPS at
5.93 to 6.72 average MSPT distributed. Main-thread CPU fell as process CPU rose 30% and 52% respectively. The control
stayed within budget, leaving throughput at saturation untested

Both portal directions worked after enabling the Nether in the copied world's Disable Dimensions rules. The sorter sent
seven items to the receiver and zero to the other hoppers. Receiver contents survived datapack reload, `save-all flush`,
clean stop and restart. The Nether portal block survived restart, and saved force-load tickets were registered when
chunks became ready

Polymer reported missing chunk packet context on a region worker during player chunk delivery. Client rendering remains
unverified with Carpet players. Revisit once supported versions start together and Polymer packet context is verified

## Next tests

Measure positive `in.frozen` lookups before indexing chilled targets by dimension. Check re-hits, expiry,
entity removal, reloads, save/load, dimension changes and random update order. Scoreboard holders can
outlive a loaded entity

- **Single-score entity predicates**

  Measure after the empty-lookup work. The parser can bind one objective name and range at parse time to avoid map
  iteration, while retaining live objective and score reads and the current predicate order

- **Fabrolia region ticking**

  Revisit the [local comparison](server-workloads.md#fabrolia-on-the-modded-263-stack) when supported LibJF
  and Lithium versions can start together and Polymer's chunk packet context is verified. Measure island TPS and
  whole-process CPU with a workload that reaches the control's tick budget

- **Parallel dimension ticks**

  Measure the sum of serial dimension tick times minus the longest dimension per tick as an upper bound. Compare one hot
  farm with split dimension load. Keep global state and cross-dimension transitions in the correctness checks.
  [SparklyPower design](https://github.com/SparklyPower/SparklyPaper/blob/main/docs/PARALLEL_WORLD_TICKING.md) ·
  [Tickweave limitations](https://github.com/Chaosnico9000/tickweave#grenzen)

- **Shared packet encoding**

  Count identical broadcasts after per-client transformations before trying to reuse serialized packets. Measure
  encoding CPU and bytes, and check Polymer, protocol state and packet order.
  [Minestom grouped sending](https://github.com/Minestom/Minestom/blob/master/src/main/java/net/minestom/server/utils/PacketSendingUtils.java)

- **Player watches**

  See [VMP player tracking](entity-ticks.md#vmp-player-tracking) for the repeated scan with 3,000 TNT.
  One allocation-stall stack showed 70 ms in `NearbyEntityTracking.tick0`. Check whether the entry iterator
  allocates under sustained tracking churn before trying `fastIterator`. Preserve write-through updates and keep the
  reused entry within its iteration.

- **Scheduled datapack functions**

  A live modpack sample spent 4.55% of warmed server-thread sample weight under `TimerQueue.tick`, including entity and
  score lookups. The stored queue listed five Incendium clocks. Measure individual clocks and their entity selectors
  before changing eligibility. Include entities using Incendium effects outside the Nether

- **Map traffic during exploration**

  Compare the same routes with XMMP sync on and off, using its ACK, byte and queue counters. Record regular chunk
  delivery, Netty CPU and ACK latency. Check fair share, dimension switches and eventual delivery.
  Check compression in Krypton's `ConnectionMixin`
