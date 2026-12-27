# Player saves

[Documentation index](../README.md) · [Full pack](../benchmarks/mod-versions.md#full-pack)

## Five player autosave deadline

Keep `mixin.autosave`. Saving one player in each of the five ticks before the deadline cut the deadline tick
by 55% and 63%. The six ticks together also took less time. Overall p99 rose in both pairs as the five early
saves spread the cost over more ticks

| Order | Early saves | Deadline ms | Six ticks ms | Overall p99 MSPT |
| ----- | ----------- | ----------: | -----------: | ---------------: |
| A1    | Off         |       38.86 |        49.71 |             4.29 |
| B1    | On          |       17.36 |        46.00 |             4.74 |
| B2    | On          |       15.23 |        46.54 |             4.41 |
| A2    | Off         |       40.88 |        56.22 |             4.08 |

Each 2,400-tick sprint had one deadline at offset 598. Both walkers reached 27 waypoints. Harvests and placements
varied by one and kills ranged from 57 to 59. B1 peaked at 25.32 ms during GC after the save window

Keep scanning the roster. A cursor saved 47 to 191 ns per selection cycle with six to ten stable players.
One roster change per cycle erased the gain and added 792 B. GameTests cover late arrivals and the deadline

### Roster order

On Minecraft 26.3, `PlayerList.getPlayers()` exposes the live list. A replacement or reorder can move an
unsaved player to the front without changing the count. Neither Lithium 0.26.6 nor VMP xuX8fZOf provides a
roster revision for this loop. With six stable players the early ticks inspect 1 + 2 + 3 + 4 + 5 + 6 entries.
The deadline checks six identities again. Only the six early attempts need a result for the retry decision

## Failed JSON writes

Check both JSON writers after an early save. Minecraft logs stats and advancement write failures and returns
normally. A successful NBT write used to suppress the retry in both cases

Two GameTests block one JSON path at a time with a directory. The next early tick saves the second player.
The deadline retries the first once. Both tests read the new XP level, jump count and advancement criterion
from disk before either player disconnects

## Player save phases

NBT encoding and GZIP took a median 0.828 ms per regular save and 0.955 ms with three full Traveler's Backpacks,
excluding channel writes. Median save times were 3.162 and 3.421 ms respectively. Forcing the file and publishing
it with backup rotation each took about 0.7 ms. Both groups completed 360 early saves. Current and backup
inventories matched

`FileChannel.force(true)` covers the temporary file. These checks do not establish whether backup and rename
metadata survive an interrupted save on each filesystem

## Detached player NBT compression

Keep the worker in the test probe. During [live generation](#detached-saves-during-nether-generation) it
missed deadlines. Replaying twelve captured tags in `verification.AsyncSaveBench` saved about 1 ms at owner
p95 in both orders but added 54 to 57 kB per save. Process CPU rose in one order and matched in the other

The owner copies one tag and writes, forces and publishes the result on the next tick. One worker encodes it,
with one outstanding job and a 16 KiB output cap. At one save per 50 ms tick the replay missed no deadlines.
Current and previous files matched byte for byte and decoded in order. A stalled worker triggered a synchronous
write and the probe discarded its late result. The replay excludes live capture and generation contention

Build the probe with `testProbeJar`. Pass a fresh output directory, `AB` or `BA` and the snapshot paths

## Detached saves during Nether generation

The worker lowered overall p99 in both pairs. Save-window p99 and the longest tick rose, and both async runs
generated fewer chunks. With two C2ME workers on three cores, twelve players completed 108 saves across nine
windows. Four explorers made 36 moves into fresh terrain per run. Save p99 covers 117 ticks including deadlines

| Run      | Overall p99 MSPT | Save p99 MSPT | Max MSPT | New chunks | Synchronous saves |
| -------- | ---------------: | ------------: | -------: | ---------: | ----------------: |
| A1 sync  |             91.3 |          59.9 |      837 |      1,707 |               108 |
| B1 async |             87.0 |          61.7 |    1,440 |      1,562 |                 3 |
| B2 async |             69.2 |          75.2 |    1,388 |      1,545 |                47 |
| A2 sync  |            110.5 |          51.9 |    1,317 |      1,583 |               108 |

Queue p95 rose from 2.4 ms in B1 to 30.2 ms in B2. Four B2 saves fell back at the deadline. The probe discarded
their late results. B2 was repeated after the probe started counting successful deadline replacements.
Current and previous files held the expected inventories
