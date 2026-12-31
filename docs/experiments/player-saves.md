# Player saves

[Documentation index](../README.md) · [Full pack](../benchmarks/mod-versions.md#full-pack)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

## Five player autosave deadline

`mixin.autosave` saved one player per tick for five ticks before the deadline at tick 598 of each 2,400-tick sprint

| Order | Early saves | Deadline ms | Six ticks ms | Overall p99 MSPT |
| ----- | ----------- | ----------: | -----------: | ---------------: |
| A1    | Off         |       38.86 |        49.71 |             4.29 |
| B1    | On          |       17.36 |        46.00 |             4.74 |
| B2    | On          |       15.23 |        46.54 |             4.41 |
| A2    | Off         |       40.88 |        56.22 |             4.08 |

Spreading saves cut the deadline tick by 55% and 63% but raised overall p99 in both pairs.
Kill counts varied and the B1 peak overlapped GC after the save window

### Roster order

A player can move to the front of `PlayerList.getPlayers()` without changing the count.
One roster change erased the cursor's small saving and added 792 B. Takt scans the roster each time

## Failed JSON writes

Minecraft logs failed stats and advancement writes without throwing. A successful NBT write used to
suppress the retry. Takt checks both JSON writers and retries at the deadline

## Player save phases

Three full Traveler's Backpacks added 0.26 ms to the median save. Encoding and compression took under
1 ms. Flushing the file and replacing it with backup rotation took about 0.7 ms each

`FileChannel.force(true)` covers the temporary file. Backup and rename durability after interruption remains untested

## Detached player NBT compression

In `verification.AsyncSaveBench`, moving compression to a worker cut owner-thread p95 by about 1 ms
but added 54 to 57 kB per save. The worker stays in the test probe because it missed deadlines during
[live generation](#detached-saves-during-nether-generation)

## Detached saves during Nether generation

With two C2ME workers on three cores, twelve players completed 108 saves across nine windows. Four explorers
made 36 moves into fresh terrain per run. Save p99 covers 117 ticks including deadlines

| Run      | Overall p99 MSPT | Save p99 MSPT | Max MSPT | New chunks | Synchronous saves |
| -------- | ---------------: | ------------: | -------: | ---------: | ----------------: |
| A1 sync  |             91.3 |          59.9 |      837 |      1,707 |               108 |
| B1 async |             87.0 |          61.7 |    1,440 |      1,562 |                 3 |
| B2 async |             69.2 |          75.2 |    1,388 |      1,545 |                47 |
| A2 sync  |            110.5 |          51.9 |    1,317 |      1,583 |               108 |

The worker lowered overall p99, but saves took longer at p99 and both runs generated fewer chunks.
Four saves fell back to synchronous writes at the deadline in B2
