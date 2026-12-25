# Player saves

[Documentation index](../README.md)

## Five player autosave deadline

We toggled `mixin.autosave` in the [full pack](../benchmarks/mod-versions.md#full-pack) with the save trace probe.
Each fresh JVM ran 7,200 warm-up ticks and 2,400 measured ticks uncapped. The probe armed one autosave before
the sprint. The deadline was 598 ticks after the first measured tick in every run

Both walkers reached 27 waypoints. Harvests and placements were 240, 241, 240 and 240 in run order. CPU and
server columns give ms/tick. MB is process allocation per tick

| Run | Patch |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | ----- | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   | Off   | 402.73 | 2.16 / 3.24 / 4.29 / 38.86 | 3.24 |   2.43 | 2.161 |    58 |
| 2   | On    | 392.94 | 2.23 / 3.22 / 4.74 / 25.32 | 3.50 |   2.45 | 2.180 |    58 |
| 3   | On    | 407.47 | 2.13 / 3.23 / 4.41 / 15.23 | 3.33 |   2.40 | 2.156 |    57 |
| 4   | Off   | 407.17 | 2.16 / 2.91 / 4.08 / 40.88 | 3.25 |   2.38 | 2.299 |    59 |

| Run | Save ticks | Deadline (ms) | Six ticks total (ms) | Max outside GC (ms) |
| --- | ---------: | ------------: | -------------------: | ------------------: |
| 1   |          1 |         38.86 |                49.71 |               38.86 |
| 2   |          5 |         17.36 |                46.00 |               17.36 |
| 3   |          5 |         15.23 |                46.54 |               15.23 |
| 4   |          1 |         40.88 |                56.22 |               40.88 |

With the patch on, each of the five preceding ticks saved one player. Both deadline ticks were shorter, by
55% and 63%. The six-tick window includes the deadline and the five preceding ticks. Overall p99 rose in both
pairs because the five early saves now occupied separate ticks in the tail. The second run's 25.32 ms peak
occurred after the save window during GC. Keep the current scheduling

## Failed JSON writes

Minecraft logs stats and advancement write failures and returns normally. Takt now checks both writers after
the early save. A failed write leaves that player eligible for one retry when the regular autosave runs

Two GameTests block one JSON path at a time with a directory. Before the fix, both tests recorded zero
deadline attempts despite a successful NBT write. After the fix, the next early tick saves the second player
and the deadline retries the first. The tests read the new XP level, jump count and advancement criterion
from disk before disconnecting either player

## Code paths

- **Cursor for player saves**

  Saved 47 to 191 ns per selection cycle with six to ten stable players. One roster change per cycle erased the gain and
  added 792 B. GameTests cover late arrivals and the deadline

  Keep the scan. Revisit if selection appears in large stable-roster profiles

## Player save phases

The local 26.3 modpack ran with Takt, C2ME and twelve Carpet players in one prepared Nether area. Six had a regular
inventory and six also carried three full Traveler's Backpacks with 27 stacks each. After eight warmup cycles, sixty
periodic saves per player yielded 360 early saves per group. Takt ran one early save per tick. The player NBT files and
their backups decoded with the expected inventory contents

| Phase in ms per save         | Regular p50 / p95 | Backpacks p50 / p95 |
| ---------------------------- | ----------------: | ------------------: |
| Capture player NBT           |     0.343 / 0.559 |       0.467 / 0.716 |
| Create temp file             |     0.164 / 0.265 |       0.172 / 0.256 |
| Open channel                 |     0.065 / 0.104 |       0.066 / 0.103 |
| Encode NBT and GZIP          |     0.828 / 1.096 |       0.955 / 1.230 |
| Write compressed bytes       |     0.169 / 0.232 |       0.171 / 0.232 |
| Force file data and metadata |     0.702 / 1.126 |       0.700 / 1.136 |
| Close channel                |     0.038 / 0.050 |       0.037 / 0.049 |
| Publish and rotate backup    |     0.716 / 0.920 |       0.713 / 0.895 |
| Total                        |     3.162 / 3.880 |       3.421 / 4.121 |

Encoding and GZIP exclude measured writes to the file channel. The median compressed output was 8,470 B and 9,093 B
respectively. Compression took enough tick time to try [one worker](#detached-player-nbt-compression)

## Detached player NBT compression

`verification.AsyncSaveBench` replays the twelve captured player files at one save per 50 ms tick. Build the test probe
with `testProbeJar` and pass a fresh output directory, `AB` or `BA`, and the snapshot paths. The control calls the
current writer on the owner. The candidate copies the NBT on the owner, encodes it on one worker, then writes, forces
and publishes it on the next owner tick. One detached job can be outstanding, including completed output awaiting
collection. The test caps compressed output at 16 KiB and falls back to the synchronous writer on a missed deadline or
failed compression

| Run order   | Path  | Owner p50 / p95 / p99 ms | Process CPU ms/tick | Owner / worker B allocated per save |
| ----------- | ----- | -----------------------: | ------------------: | ----------------------------------: |
| Sync, async | Sync  |    2.860 / 3.274 / 3.746 |               2.083 |                          28,035 / 0 |
| Sync, async | Async |    1.778 / 2.298 / 2.575 |               2.474 |                     53,942 / 28,533 |
| Async, sync | Async |    1.809 / 2.242 / 2.371 |               1.367 |                     56,442 / 28,533 |
| Async, sync | Sync  |    2.827 / 3.326 / 4.097 |               1.367 |                          28,062 / 0 |

Each order ran in a separate JVM on the same three cores, with 240 save ticks per path after warmup. Async had zero
deadline misses and queue p95 of 0.046 to 0.056 ms. No collections occurred in the measured windows. Current and
previous files matched byte for byte and decoded to the expected inventory and save sequence. A stalled worker triggered
a synchronous write and its eventual result was discarded

Keep the probe for further tests. The replay cut owner p95 by about 1 ms and added about 54 to 57 kB of allocation per
save. Process CPU rose in one order and matched in the other. The replay starts with captured tags and excludes total
modded-server tick times, live save ownership and contention with generation

## Detached saves during Nether generation

Keep the worker in the benchmark probe. Overall p99 fell in both pairs, but save-window p99 and the longest tick rose.
Both async runs generated fewer chunks

The local 26.3 modpack used C2ME with two workers on three fixed cores and an 8 GiB max heap. Twelve Carpet players used
the same saved inventories in each run. Four advanced 64 blocks nine times on separate, ungenerated Nether routes. Each
720-tick run completed 36 moves and 108 player saves. The nine autosave windows began two ticks after each move to test
contention. The save-window percentiles use the same 117 ticks in every run, including the deadline ticks

CPU is process time in ms/tick. The first three MSPT values cover the entire run

| Run      | p95 / p99 / max MSPT | Save p95 / p99 MSPT | Process CPU | GC count / ms | New chunks |
| -------- | -------------------: | ------------------: | ----------: | ------------: | ---------: |
| A1 sync  |    16.9 / 91.3 / 837 |         48.5 / 59.9 |       126.1 |      16 / 570 |      1,707 |
| B1 async |  16.4 / 87.0 / 1,440 |         29.9 / 61.7 |       125.7 |      13 / 548 |      1,562 |
| B2 async |  13.5 / 69.2 / 1,388 |         35.8 / 75.2 |       118.8 |      16 / 621 |      1,545 |
| A2 sync  | 13.5 / 110.5 / 1,317 |         23.8 / 51.9 |       127.3 |      13 / 697 |      1,583 |

Async published 105 of 108 saves in B1 and 61 in B2. The remaining 3 and 47 saves completed synchronously, including
four at the B2 deadline. Those four late results were dropped. Current and previous player files decoded with the
expected inventories. Queue p95 rose from 2.4 ms in B1 to 30.2 ms in B2. One discarded B2 run was repeated after the
probe began counting successful synchronous deadline replacements

GC collection counts changed in opposite directions. Process CPU per completed chunk varied across runs

## Next tests

Measure writes, flushes and backup rotation separately. If disk I/O causes spikes, compare an ordered worker queue
with concurrent saves for one player. `FileChannel.force(true)` covers the temporary file. Test interrupted saves and
recovery on each supported filesystem before claiming durability for backup and rename metadata

Retry compression if the worker can meet deadlines under chunk generation. Compare stripped Fabric and the full pack
with C2ME, fresh chunks and lighting work. Test clustered and spread-out players separately. With Fabrolia, verify
ownership during portal hops, disconnects and shutdown first

Keep capture and file replacement on the save thread. Pass a detached tag and request ID to one worker. Include
nested tags and arrays in the copy cost. Cap input, output and queued results. Reserve space before capture and skip
early submissions when full. Track queue depth, retained bytes, delay, rejections and failures

Use an opt-in trial for early saves. Apply a bounded number of results per tick. Check session, sequence and deadline
before rotating backups. Invalidate pending results before manual saves, logout and shutdown. Retry failed early saves
synchronously with a fresh capture at the deadline. Drop stale results and release queued data on shutdown

Test a stalled worker, full queue, compression errors, failed writes and replacements, rapid relog and a late result
after a newer save. Reload both files. Compare save-window and overall p95 and p99, CPU, allocations, GC, queue delay,
fallbacks and throughput in both orders. Check that the queue clears by the deadline
