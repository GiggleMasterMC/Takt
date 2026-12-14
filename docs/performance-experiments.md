# Performance experiments

Parent: [Documentation index](README.md)

Each entry records the change, the result that drove the decision and what would justify another run. Open work belongs in the [performance ideas](performance-ideas.md). For new comparisons, keep the input JARs, workload counts and raw reports in the output directory from the [benchmark runner](development.md#compare-builds-under-load)

## Code paths

| Idea | Test and result | Decision or reason to revisit |
| --- | --- | --- |
| Walk both block-contact boxes directly | Three JVMs. Item sweeps went from 102.27 to 84.54 ns and player sweeps from 255.49 to 239.02 ns. Both saved 48 B per call. GameTests compare 2,056 traces with Vanilla and verify water/lava visit order | Shipped. Compare pack results for moving items and watch for overlap with other collision patches |
| Use a smaller set for moving block contacts | Three paired JVMs. Compact sweeps went from 93.79 to 82.50 ns and saved 128 B per item call. Player and long sweeps allocated the same. Reference traces and 100,000 boundary cases matched | The broad trial slowed mixed player sweeps by 13%. Those variants remain archived. The current two-cell guard is covered under [contact sets after the direct path](#contact-sets-after-the-direct-path) |
| Start the entity movement queue at ten slots | 360 B less per ordinary entity with compressed references. A forced 100-record sweep allocated 840 B instead of 448 B during growth. Both retained 424 B at that depth. Tests cover growth, order, folding, block effects and teleport | The first pack runs disagreed on tick tails. The [Vanilla occupancy and paired runs](#movement-queue-occupancy) isolate the retained-memory saving and check the queue together with the smaller contact set |
| Read ready chunks directly for Ichor contacts | Fluid, cauldron and chunk-edge GameTests passed. Reusing the chunk per scan saved another 5 to 11 ns in the two-dry-voxel case. Both paths allocated 72 B per call | Both trials archived. Direct reads increased CPU and allocations in the full pack, despite slightly better tick tails. Reuse saved no allocations. Revisit if the Ichor scan grows as a share of tick time |
| Extend the ready-chunk shortcut for natural spawning | C2ME five-chunk test went from 62.23 to 52.39 ns with four ready chunks. All-fallback went from 63.58 to 96.97 ns. Both structure-piece loops allocated 0 B | Keep the current narrower shortcut. Compare hit rates first if structure lookups become expensive again |
| Use a cursor to select the next player save | Saved 47 to 191 ns per selection cycle with a stable roster of six to ten. Changing one player per cycle erased the win and added 792 B. GameTests cover late arrivals and the save deadline | Keep the scan. Revisit for large stable rosters if selection actually shows up in profiles |
| Share empty mob sight sets | Saved 400 B before the first result and 200 B with only visible results. Cache hit timings overlapped between JVMs | Keep Vanilla's sets. Revisit if a heap profile shows many unused sets |
| Fold the sine table with Vanilla indexing | All 65,536 table entries matched bit for bit with a special half-turn value. Another 2,097,152 angles plus numeric edge cases matched for both sine and cosine. The local branch-based lookup cut the array from 256 KiB to about 64 KiB, and the median went from 0.61 to 1.07 ns on nearby angles and from 0.58 to 4.69 ns on random angles across three JVMs | Archive this implementation. The published 26.3 Lithium JAR already provides its own compact table |
| Use a Boolean clip check for one fluid box | Matched Vanilla on 423,328 cases, including extreme coordinates, degenerate boxes and epsilon boundaries. A crossing went from 12.16 to 6.95 ns and 64 to 0 B per call in three JVMs. The Vanilla water workload recorded 9 of 482 execution samples and 34 of 5,597 MiB of sampled allocation weight under `collidedWithFluid` | Keep as a measured prototype. Profile an area with sustained fluid collision cost before adding a separate runtime path |

## Server runs

### Stripped mixed workload

Minecraft 26.3 with Java 25, three physical cores and an 8 GiB maximum heap. Three runs per variant on the stripped stack with 900 measured ticks each. All runs counted 10 arrivals on each route, 22 kills, 90 harvests and 90 placements. The movement queue always ran second in this version of the runner

| Variant | p95 / p99 MSPT | CPU ms/tick | Process MB allocated/tick | GC count / time |
| --- | ---: | ---: | ---: | ---: |
| Control | 11.51 / 13.50 | 18.98 | 4.18 | 4 / 66 ms |
| Smaller movement queue | 12.26 / 16.48 | 19.67 | 4.33 | 6 / 81 ms |
| Direct Ichor lookup | 12.94 / 16.11 | 19.17 | 4.14 | 2 / 54 ms |

The control had the lowest tick tails. Median post-GC heap was 1,026 MiB for control, 1,028 MiB for movement and 1,033 MiB for Ichor. JFR's heap samples include a short interval before and after the tick window

### Full mixed workload

Three runs per variant, rotating all run positions. Each measured 600 ticks with seven arrivals per route, 15 kills, 60 harvests and 60 placements. JFR events are limited to the exact measurement window

| Variant | p95 / p99 MSPT | CPU ms/tick | Process MB allocated/tick | GC count / time | Heap after GC |
| --- | ---: | ---: | ---: | ---: | ---: |
| Control | 11.28 / 14.45 | 19.45 | 3.23 | 2 / 32 ms | 964 MiB |
| Smaller movement queue | 10.29 / 12.50 | 18.54 | 3.25 | 1 / 22 ms | 974 MiB |
| Direct Ichor lookup | 10.65 / 13.53 | 21.15 | 3.29 | 1 / 22 ms | 978 MiB |

### Moving drops

The full pack ran the stock and compact variants in both orders. All four 400-tick runs counted 2,304 moving entities at the measurement boundaries and 61,632 channel passes, with zero items lost. The JARs differed in one class. The same return commands were timed in both variants

| Variant | p95 / p99 MSPT | CPU ms/tick | Process MB allocated/tick | GC pauses / total time | Heap after GC |
| --- | ---: | ---: | ---: | ---: | ---: |
| Stock | 14.67 / 20.51 | 19.80 | 10.99 | 4.5 / 36.5 ms | 822 MiB |
| Compact | 11.56 / 14.14 | 16.56 | 10.38 | 2.5 / 48.1 ms | 826 MiB |

Allocations and tick tails fell in both pairs. Sampled long-array allocation weight in the moving contact path fell from about 454 to 245 MiB per run. GC pauses were less frequent and took slightly more time in total. The retained-heap samples stayed close

The flock control kept 320 chickens in both runs and tested both orders. Median p95 rose from 3.64 to 4.20 ms. Restricting the smaller set to boxes under half a block tall still saved 0.61 MB per tick in a new moving-drop pair. Its p99 rose from 15.71 to 16.89 ms, and the flock countercheck showed p95 of 4.31 ms versus 4.03 ms. Keep both versions in the benchmark archive

### Nether generation

The full pack generated 289 new chunks in 15.77 s (18.32 chunks/s). JFR recorded 19 GC pauses totaling 1,043 ms. Two C2ME workers accounted for 1,744 of 1,840 execution samples. Palette reads and noise dominated alongside structure work. Template decoding appeared in 91 samples and Lithostitched in 103. Use this baseline to compare cold and warm runs with the same target chunks before changing how templates are loaded

### Archived contact sets on Vanilla

Retested both old set sizes with Minecraft 26.3, the Fabric loader, Takt and the benchmark probe. The moving-drop runs all recorded 2,304 moving entities at both boundaries and 55,296 channel passes during 360 measured ticks

| Variant | p95 / p99 MSPT | CPU ms/tick | Process MB allocated/tick | GC pauses / total time | Heap after GC |
| --- | ---: | ---: | ---: | ---: | ---: |
| Stock | 17.70 / 28.81 | 17.53 | 12.19 | 3 / 74.4 ms | 156 MiB |
| Compact | 17.21 / 33.72 | 16.78 | 11.36 | 4 / 101.5 ms | 156 MiB |
| Short boxes only | 17.22 / 35.09 | 17.66 | 11.38 | 4 / 96.1 ms | 156 MiB |

Both variants allocated less in the water run, while p99 and total GC-pause time increased. The 320-chicken control had p99 of 5.71 ms for stock, 7.03 ms for the compact set and 5.83 ms for the short-box guard. Keep both variants in the archive

### Direct geometry and a bit mask

Both prototypes matched 2,056 existing and 160,000 generated Vanilla block-visit traces, including step numbers and early exits. The direct path proves there are no intermediate hits, then excludes the start bounds from the destination visit. The mask keeps the Vanilla sweep and stores up to eight local cells in a bit mask

| Three fresh JVMs | Stock | Direct geometry | Local bit mask |
| --- | ---: | ---: | ---: |
| Water-like item sweeps | 71.26 ns / 591 B | 45.36 ns / 157 B | 67.36 ns / 295 B |
| Player sweeps | 150.96 ns | 150.00 ns | 165.79 ns |

On the Vanilla water fixture, prototype medians were 35.11 ms p99 and 12.15 MB/tick for stock, 19.29 ms and 10.53 MB/tick for direct geometry, and 19.82 ms and 10.27 MB/tick for the mask. All 2,304 drops stayed present and moving. The runs counted 55,296 or 56,160 channel passes, so the exact interval work varied by about 1.6%. The mask's player cost makes it a weaker candidate than geometry

Sharing an endpoint loop between the direct and set-based paths saved 1.41 MB/tick in two 400-tick water runs. Process CPU rose from 15.12 to 16.31 ms/tick and median p99 rose from 21.02 to 25.50 ms. The two versions recorded 61,632 or 62,208 channel passes. The shared loop is archived with these runs. The separate direct path leaves the existing set-based loop in place

### Separate direct path

The resting and moving fixtures contain 2,304 drops each on Minecraft 26.3. Two runs per variant used resting drops, four used moving drops and two used 320 chickens. Each run followed 180 warm-up ticks with 720 sampled ticks. The water runs counted exactly 110,592 channel passes each and include the commands that recycle the drops

| Workload | Variant | p95 / p99 MSPT | CPU ms/tick | Process MB allocated/tick | GC pauses / total time |
| --- | --- | ---: | ---: | ---: | ---: |
| Resting drops | Stock | 8.09 / 9.71 | 8.51 | 4.02 | 3 / 99.8 ms |
| Resting drops | Direct | 7.39 / 9.85 | 7.80 | 4.01 | 3 / 109.9 ms |
| Moving drops | Stock | 14.44 / 23.16 | 14.85 | 11.85 | 7 / 153.5 ms |
| Moving drops | Direct | 14.21 / 23.47 | 14.40 | 10.52 | 6.5 / 144.0 ms |
| Flock | Stock | 4.45 / 5.51 | 5.18 | 2.03 | 1 / 51.8 ms |
| Flock | Direct | 5.71 / 16.44 | 5.96 | 2.03 | 1 / 56.9 ms |

The water pairs agree on lower allocation. Tick tails vary by pair. In one pair, the resting and moving JVMs had their longest tick at about the same wall-clock time on separate cores, before their respective GC pauses. The two direct flock runs had p99 of 5.69 and 27.18 ms. The latter coincided with up to 91% host CPU use, while the profiled JVM itself was under 2%. Treat the allocation savings as measured and keep the flock result open until a quieter countercheck

### Contact sets after the direct path

Separate instrumented runs counted 233,400 stationary contacts and zero moving sets with 2,304 resting drops. In the water run, 261,943 calls used the direct path and 153,779 still needed the set. Every one of those sets held two distinct cells. The timed candidate starts the same `LongOpenHashSet` at two entries for boxes under half a block tall whose swept bounds span at most two cells. The survey is separate from the timed JARs

### Movement queue occupancy

In the Vanilla observer runs no entity queued more than one movement record at a time. All 2,304 resting items kept an empty queue, and all 2,304 moving items used one slot. The 320 chickens used one slot during their first fall and then drained empty queues. A second fixture with five Carpet players confirmed a peak of one record per player and per moving item in that workload

In the focused in-game verification, stock kept a backing array of length 101 and the smaller queue grew from 11 to 24, 50 and 102 at high occupancy. The backing array for an ordinary entity falls from 424 B to 64 B with compressed references and 8-byte alignment. That is 810 KiB for 2,304 live entities without growth. A forced busy entity allocates more during growth once and retains the same final array size. Fold order at the 100-record limit, drain order, tail removal and teleport were checked separately from timing

### Contact set and queue together

Use the direct math path in all four variants. Test the original capacities, queue only, contact only and both with the same fixtures, then repeat in reverse order. Report heap retained by the queue separately from the contact set's temporary allocations. Both variants keep the Vanilla data structures

| Workload | Variant | p95 / p99 MSPT | CPU ms/tick | Process MB allocated/tick | GC pauses / total time |
| --- | --- | ---: | ---: | ---: | ---: |
| Resting drops | Original capacities | 8.58 / 10.07 | 8.94 | 4.00 | 3 / 124.5 ms |
| Resting drops | Queue only | 7.90 / 9.58 | 8.93 | 3.94 | 3 / 106 ms |
| Resting drops | Contact only | 8.73 / 10.55 | 9.28 | 3.94 | 3 / 106.5 ms |
| Resting drops | Both | 7.61 / 9.21 | 8.18 | 4.03 | 3 / 105.5 ms |
| Moving drops | Original capacities | 15.46 / 23.46 | 15.58 | 10.31 | 7 / 156 ms |
| Moving drops | Queue only | 13.46 / 15.97 | 13.90 | 10.21 | 6.5 / 147 ms |
| Moving drops | Contact only | 13.80 / 18.16 | 15.69 | 9.73 | 6 / 137 ms |
| Moving drops | Both | 13.39 / 16.28 | 13.49 | 9.75 | 6 / 134.5 ms |

Each water run kept 2,304 moving drops and recorded 110,592 passes with no item loss. The combined variant allocated less than the control in both orders. The contact-only variant and the combination traded places on allocation between orders. The p99-rank group contained eight ticks per run. In the control, seven overlapped GC in both orders. The combined variant had six overlaps in each run, so read those tail timings alongside the pause counts

All resting runs kept 2,304 drops. The combined result showed similar allocation and lower CPU in both orders. The contact survey found no sets to shrink there. The measured queue savings are in the backing arrays that live with the entities. Across these fixtures the two changes had different sources of savings. We found no repeatable penalty from using them together

Two follow-up runs per variant kept 320 chickens for 480 measured ticks each. Median p95/p99 was 3.67/4.81 ms before the math changes, 3.60/4.84 ms with math alone and 3.64/4.36 ms with all changes. Process CPU was 5.11, 5.29 and 5.78 ms/tick respectively. Both combined runs used more process CPU than their controls, with uneven host load and too few samples in the changed methods to attribute the difference

JFR put the original spike cluster alongside roughly 91% machine CPU load and 1.4% JVM CPU load. One tick overslept its requested park by about 47 ms. A separate 62 ms GC pause came later

Another run used 720 warm-up ticks, 600 measured ticks and both launch orders. All runs kept 320 chickens and finished before the first possible egg. The combined variant's median p99 was 4.21 ms against 5.12 ms for the control. Direct server-thread CPU was 2.99 against 3.15 ms/tick and process CPU was 4.24 against 4.48 ms/tick. The lead switched with run order, so the earlier CPU increase did not repeat and these runs give no consistent speedup estimate

### First face time at a voxel boundary

`VoxelCrossing` handles an undefined first-face time at a finite corner by starting that axis at time zero. Ordinary finite times and axes that never cross keep their original values. GameTests cover these helper results and compare the block-visit order against Vanilla. The frequency of the numeric edge case in normal play remains unknown

### Per-entity visited blocks

Instrumented Vanilla runs counted the number of keys immediately before clearing each entity's set. The 2,304 resting drops peaked at zero, the 2,304 moving drops at two and the 320 chickens at one. This set lives with the entity for its whole lifetime and is separate from the temporary set used by a single moving sweep

The candidate starts the same `LongOpenHashSet` at four expected entries. In Java 25 with the bundled Fastutil, its backing array drops from 33 to nine long slots, saving 192 B per entity before growth. A separate comparison matched 169,984 visit decisions and 10,000 clears, including repeated keys, the zero key and sets that grew past the initial capacity. The in-game counts and timing runs used separate builds

| Workload | Variant | p95 / p99 MSPT | Process CPU ms/tick | Process MB allocated/tick |
| --- | --- | ---: | ---: | ---: |
| Resting drops | Current | 9.80 / 12.16 | 10.35 | 3.87 |
| Resting drops | Smaller set | 8.63 / 10.63 | 10.12 | 3.97 |
| Moving drops | Current | 18.01 / 24.38 | 16.70 | 9.89 |
| Moving drops | Smaller set | 18.16 / 27.77 | 17.56 | 10.03 |

Each pair ran in both orders with 480 measured ticks. The moving runs recorded exactly 73,728 channel passes apiece. The retained array saving is independent of the process allocation rate shown in the table

With 720 measured ticks, the water p95/p99 went from 14.46/16.96 to 17.11/25.18 ms and process CPU from 15.27 to 16.25 ms/tick. The individual pairs disagreed. One candidate run counted 864 extra passes (about 0.8%). In the mixed modpack, action counts matched in both orders and p95/p99 went from 10.97/13.80 to 11.90/15.27 ms. Process CPU fell from 33.66 to 31.86 ms/tick while process allocation rose from 3.45 to 3.73 MB/tick

Archive the four-entry candidate and the occupancy probe. The backing array saving is known, but faster resting-drop ticks came alongside worse median tick tails in the water and mixed workloads. Revisit when retained heap from visited-block sets is a measurable problem across a wider range of live entity types

### Item merge queries in dense and spread drops

Both fixtures add 5,184 one-item drops over 960 measured ticks after a 600-tick warm-up. The dense fixture packs each wave into 36 groups. The spread fixture splits every group into four, outside each other's merge range. Both retain all 8,640 item units by the end, including warm-up drops

| Layout | Merge queries | Returned candidates | Successful merges | Merge query and apply time |
| --- | ---: | ---: | ---: | ---: |
| Dense | 936 | 5,688 | 5,112 | 0.0095 ms per tick |
| Spread | 8,640 | 10,368 | 5,184 | 0.0140 ms per tick |

The probe measures the entire `ItemEntity.mergeWithNeighbours` call, including the cost of recording query and merge counters. A pair of clock reads cost about 28 to 30 ns in isolation. Uninstrumented JFR runs sampled the merge once or less per fixture. Most sampled `EntitySection.getEntities` calls under `ItemEntity.tick` came from the movement and collision paths. A packed candidate buffer would target a small share of the measured cost. Revisit after a profile with more merge queries or larger candidate lists

### Structure template cache during exploration

Two fresh Minecraft 26.3 worlds visited the same six naturally generated plains villages by loading their chunks at normal tick rate. One server ran Takt diagnostics alone. The other added ModernFix 5.27.21-build.1 with its default template cache. The route took 424 and 435 ticks. Both loaded each of the same 251 template IDs once, with zero conversions and zero resource reloads

A separate control placed an older template twice, reloaded resources and placed it again. Both servers reported two loads and two conversions. The second placement used the cache and the first placement after reload read the old file again. This test covers a short exploration route at ordinary heap usage. Revisit if a longer live capture reports repeated loads without a resource reload or explicit removal
