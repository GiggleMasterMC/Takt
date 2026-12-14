# Performance experiments

Parent: [Documentation index](README.md)

Each entry records the change, the result that drove the decision and what would justify another run. Open work belongs in the [performance ideas](performance-ideas.md). For new comparisons, keep the input JARs, workload counts and raw reports in the output directory from the [benchmark runner](development.md#compare-builds-under-load)

## Code paths

| Idea | Test and result | Decision or reason to revisit |
| --- | --- | --- |
| Walk both block-contact boxes directly | Three JVMs. Item sweeps went from 102.27 to 84.54 ns and player sweeps from 255.49 to 239.02 ns. Both saved 48 B per call. GameTests compare 2,056 traces with Vanilla and verify water/lava visit order | Shipped. Compare pack results for moving items and watch for overlap with other collision patches |
| Use a smaller set for moving block contacts | Three paired JVMs. Compact sweeps went from 93.79 to 82.50 ns and saved 128 B per item call. Player and long sweeps allocated the same. Reference traces and 100,000 boundary cases matched | Archived. The broadest guard slowed mixed player sweeps by 13%. Smaller guards improved heavy item transport and showed higher flock tick tails. Revisit with allocation and callback counts from an item-heavy live profile |
| Start the entity movement queue at ten slots | 360 B less per ordinary entity with compressed references. A forced 100-record sweep allocated 840 B instead of 448 B during growth. Both retained 424 B at that depth. GameTests cover growth, order, folding, block effects and teleport | Archived. Full-pack tick tails improved, stripped-pack tails worsened and both retained-heap samples stayed within run-to-run spread. Revisit with enough live entities to isolate the expected heap reduction |
| Read ready chunks directly for Ichor contacts | Fluid, cauldron and chunk-edge GameTests passed. Reusing the chunk per scan saved another 5 to 11 ns in the two-dry-voxel case. Both paths allocated 72 B per call | Both trials archived. Direct reads increased CPU and allocations in the full pack, despite slightly better tick tails. Reuse saved no allocations. Revisit if the Ichor scan grows as a share of tick time |
| Extend the ready-chunk shortcut for natural spawning | C2ME five-chunk test went from 62.23 to 52.39 ns with four ready chunks. All-fallback went from 63.58 to 96.97 ns. Both structure-piece loops allocated 0 B | Keep the current narrower shortcut. Compare hit rates first if structure lookups become expensive again |
| Use a cursor to select the next player save | Saved 47 to 191 ns per selection cycle with a stable roster of six to ten. Changing one player per cycle erased the win and added 792 B. GameTests cover late arrivals and the save deadline | Keep the scan. Revisit for large stable rosters if selection actually shows up in profiles |
| Share empty mob sight sets | Saved 400 B before the first result and 200 B with only visible results. Cache hit timings overlapped between JVMs | Keep Vanilla's sets. Revisit if a heap profile shows many unused sets |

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
