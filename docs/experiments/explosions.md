# TNT explosions

[Experiments](../README.md#experiments) | [TNT test setup](../benchmarks/README.md#tnt-explosions)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

These results use the current [TNT keys](../server.md#tnt-settings) even for earlier builds. The standard test ran
7,200 warm-up ticks and 2,400 measured ticks (120 waves of 13 TNT) per JVM. Large bursts used 10,000 TNT in one
tick. CPU and allocations cover the server thread unless noted

## Visibility between charges

`mixin.tnt.visibility` is on by default. Takt scans the live sections between the blast center and each target,
including both ends. Missing chunks or obstacles require Minecraft's raycast.
[Stacked TNT](#stacked-tnt-on-a-full-block) needs a fresh floor check per target because a hit callback can change
the block

### Allocation profiles

With visibility off, repeat bursts allocated either 14.19 or 18.56 GB. JFR attributed about 4.5 GB in each costlier
run to a Mixin callback that Polymer Core creates during collision checks. The recordings didn't explain why the JVM
retained those allocations

Takt skips collision checks in air. Even before the switch to integer bounds, the scan cut repeat allocations from
14.19 GB to about 1.1 GB, though small-wave p99 rose in both pairs

### Integer bounds

A used the original visibility shortcut. B scanned once with integer bounds to avoid two temporary `BlockPos`
objects per target

| Run | Wave CPU ms/tick | p99 / max ms | First burst s | Repeat s | Repeat CPU s | Repeat GB |
| --- | ---------------: | -----------: | ------------: | -------: | -----------: | --------: |
| A1  |             0.33 | 3.10 / 60.33 |          9.78 |     1.58 |         1.25 |     0.727 |
| B1  |             0.27 | 1.63 / 20.57 |          7.66 |     0.97 |         0.95 |     0.741 |
| B2  |             0.27 | 1.47 / 18.98 |          7.57 |     1.09 |         1.00 |     0.717 |
| A2  |             0.32 |  2.00 / 3.25 |          7.77 |     1.10 |         1.00 |     0.727 |

Integer bounds reduced wave p99 and CPU time in both pairs. GC pauses accounted for most of B's peak ticks. Repeat
bursts showed no consistent allocation savings

### Final visibility toggle

The full pack ran with the scan off (A) and on (B), without damage skipping or large bursts

| Run | Server CPU ms/tick | Server kB/tick | p99 ms | Max ms | Blast median ms |
| --- | -----------------: | -------------: | -----: | -----: | --------------: |
| A1  |              0.280 |          137.2 |  1.316 |   1.95 |           1.239 |
| B1  |              0.293 |          138.4 |  1.401 |   2.30 |           1.297 |
| B2  |              0.280 |          136.0 |  1.490 |  10.09 |           1.315 |
| A2  |              0.260 |          134.3 |  1.476 |  25.77 |           1.313 |

The scan raised CPU time and p99 in both main comparisons, though extra samples reversed the p99 result. Takt
enables the scan for the allocation savings in large bursts. `mixin.tnt.visibility=false` disables it

### CPU cost of 13 TNT

The [wave probe](../benchmarks/README.md#small-tnt-waves) counted millions of server cycles across 120 setup ticks,
120 blast ticks and 2,160 other ticks. CPU time in ms includes work between ticks

| Run | Setup | Blast | Other |    CPU |   TPS | p95 ms | p99 ms | Max ms | B/tick |
| --- | ----: | ----: | ----: | -----: | ----: | -----: | -----: | -----: | -----: |
| A1  | 423.1 | 709.0 | 1,681 | 765.63 | 2,556 |  1.185 |  1.742 |  29.26 | 135400 |
| B1  | 380.8 | 683.5 | 1,529 | 687.50 | 2,830 |  1.151 |  1.607 |  24.06 | 137009 |
| B2  | 427.8 | 714.4 | 1,690 | 765.63 | 2,650 |  1.249 |  1.610 |  33.27 | 137177 |
| A2  | 409.0 | 691.1 | 1,575 | 703.13 | 2,853 |  1.257 |  1.494 |   7.68 | 137960 |

CPU time changed direction between pairs. Most extra cycles fell outside blast ticks, when the hook couldn't run.
The scan still sent all 7,920 targets to `getSeenPercent` because the ray margin reached the obsidian floor

### Stacked TNT on a full block

Takt skips raycasts when a stacked charge and the blast center fit in one air cell above a full block. The center
must sit above the floor so every ray from the bottom face points up. Fences, dynamic shapes, missing chunks and
obstacles still require Minecraft's raycast

Only B checked the floor. Blast metrics cover 120 ticks (median ms, total cycles in millions and mean allocation in
decimal kB). Other metrics cover all 2,400 ticks

| Run | Blast ms | Cycles | Alloc kB | CPU ms |   TPS | p95 ms | p99 ms | Max ms |
| --- | -------: | -----: | -------: | -----: | ----: | -----: | -----: | -----: |
| A1  |    1.321 |  670.0 |    514.3 | 656.25 | 2,987 |  1.212 |  1.504 |   5.11 |
| B1  |    1.185 |  621.3 |    377.7 | 656.25 | 3,074 |  1.083 |  1.357 |   2.20 |
| B2  |    1.280 |  663.0 |    372.2 | 734.38 | 2,845 |  1.150 |  1.505 |   5.84 |
| A2  |    1.423 |  728.7 |    533.5 | 750.00 | 2,617 |  1.258 |  1.663 |   4.08 |

The floor check eliminated 213,840 rays per run, cut median blast time by about 10% and saved 16 to 19 MB across
blast ticks. Total CPU time barely changed

### Earlier visibility tests

The [full pack](../benchmarks/mod-versions.md#full-pack) tested the original single-section shortcut for one tick
per size, including probe overhead

|   TNT | Checks off / on | Visibility ms off / on | Tick ms off / on |
| ----: | --------------: | ---------------------: | ---------------: |
|   100 |     4,172 / 282 |           31.51 / 6.24 |   164.86 / 76.60 |
|   500 |    65,542 / 977 |         306.38 / 20.34 | 886.90 / 1267.16 |
| 1,000 | 233,126 / 1,808 |         645.00 / 21.76 | 1306.44 / 627.94 |

At 500 TNT, work outside visibility checks grew from 466 to 967 ms. Checking across sections cut visibility calls
from 100,606 to 2,289 in a separate repeat with 10,000 TNT

## Damage and knockback

`mixin.tnt.damage` skips damage between ordinary primed TNT charges by default and preserves knockback. Takt
requires the standard calculator and preserves modified damage callbacks. `mixin.tnt.damage=false` forces those
calls

Skipping 7,381,598 damage calls per loaded burst cut mean tick time from 645.6 to 579.6 ms across 12 bursts per
setting. The p99 increase with 13 TNT didn't recur in two instrumented comparisons

Takt checks distances in hit order because one hit can move a later target. Reusing the normalized distance slowed
entity processing in both pairs

### HotSpot inlining in hurtEntities

On Temurin 25.0.5.1 the [optional C2 profile](hurt-entities.json) cut loaded burst time by 22% but raised server CPU
use by 7% in 13-TNT waves. Only large stacks justify enabling it

The profile prevents HotSpot from inlining five calls in `hurtEntities`. JFR then stopped sampling temporary vectors
from `subtract`, `normalize` and `scale`, each worth 295 MB per loaded burst

Takt never loads the profile itself. Place both options before `-jar` and run from the repo root or supply an
absolute JSON path. Removing both restores JVM defaults

```text
-XX:+UnlockDiagnosticVMOptions -XX:CompilerDirectivesFile=docs/experiments/hurt-entities.json
```

Each order compared HotSpot defaults (A) with the profile (B) over six loaded bursts per variant. Times are in ms
and MB are decimal

| Order | Tick A/B | CPU A/B |   MB A/B |  Max A/B |
| ----- | -------: | ------: | -------: | -------: |
| ABBA  |  892/687 | 833/661 | 1265/671 | 1048/731 |
| BAAB  |  911/715 | 786/680 | 1091/674 | 1121/810 |

JVM or mod changes require a fresh check of method names and inlining decisions

### Damage with visibility enabled

The full pack ran with visibility on. Ray waits count recorded JFR park events during chunk reads. Variable client
CPU use ruled out wave timings

| Damage | First s | Ray waits s | Repeat s | Repeat CPU s | Repeat MB |
| ------ | ------: | ----------: | -------: | -----------: | --------: |
| Off    |    8.18 |        5.57 |     1.04 |         0.95 |       771 |
| On     |   10.16 |        7.08 |     1.44 |         1.13 |       720 |
| On     |    7.96 |        5.17 |     1.11 |         1.00 |       719 |
| Off    |    6.90 |        1.10 |     0.95 |         0.91 |       721 |

Skipping damage eliminated team lookups for TNT pairs without reducing CPU time in either repeat. The slowest first
burst spent 7.08 s waiting for chunks and only 1.52 s on CPU

### Team lookups and visibility

For plain primed TNT pairs, `mixin.tnt.teams` skips the target's team lookup when the source has no team. Takt
rechecks the source on every hit because it can join a team between hits

The test left damage callbacks on because `mixin.tnt.damage` skips the entire check for standard TNT pairs

| Run | Hook | First ms | CPU ms | First MB | Repeat ms | CPU ms | Repeat MB |
| --- | ---- | -------: | -----: | -------: | --------: | -----: | --------: |
| A1  | Off  |    6,957 |  1,250 |      938 |     1,229 |    969 |       718 |
| B1  | On   |    6,424 |    953 |      850 |       801 |    797 |       772 |
| B2  | On   |    6,695 |  1,000 |      802 |       854 |    844 |       719 |
| A2  | Off  |    7,099 |  1,359 |      927 |     1,099 |    875 |       714 |

| Run | Wave CPU ms/tick | kB/tick | p99 / max ms | Blast median / max ms |
| --- | ---------------: | ------: | -----------: | --------------------: |
| A1  |            0.260 |   128.6 |  1.33 / 1.74 |           1.23 / 1.68 |
| B1  |            0.293 |   132.8 |  1.30 / 3.54 |           1.22 / 2.92 |
| B2  |            0.241 |   126.8 |  1.41 / 8.50 |           1.19 / 4.76 |
| A2  |            0.313 |   131.0 |  1.41 / 2.40 |           1.31 / 2.40 |

The hook nearly halved team reads and cut first-burst CPU time by 24% and 26%. Repeats also used less CPU but
allocated more. The hook defaults to on. `mixin.tnt.teams=false` restores both reads

### Team checks in 13-TNT waves

Replacing `@WrapOperation` with a cancellable `@Inject` still cost 24 bytes per TNT pair. Takt uses the wrapper so
other hooks can chain

The last column totals team time in each run's longest blast tick

| Run | Hook | CPU ms/tick | kB/tick | p99 / max ms | Blast median / max ms | Teams µs |
| --- | ---- | ----------: | ------: | -----------: | --------------------: | -------: |
| A1  | Off  |       0.306 |   132.6 |  1.40 / 3.33 |           1.34 / 3.06 |      4.0 |
| B1  | On   |       0.280 |   130.8 |  1.37 / 2.47 |           1.23 / 1.72 |      5.2 |
| B2  | On   |       0.299 |   129.6 |  1.80 / 6.46 |           1.33 / 5.81 |      9.5 |
| A2  | Off  |       0.286 |   131.5 |  1.38 / 8.39 |           1.27 / 2.12 |      3.3 |

Both runs with the hook peaked while spawning charges, seven ticks before detonation. The probe couldn't distinguish
waiting from game events or mod hooks in the slowest blast

### Projectile tag after knockback

Minecraft checks `REDIRECTABLE_PROJECTILE` before `instanceof Projectile` (A). B skipped the tag lookup for plain
TNT pairs

| Run | Wave p99 / max ms | First s | Repeat ms | Repeat CPU ms | Repeat MB |
| --- | ----------------: | ------: | --------: | ------------: | --------: |
| A1  |       1.69 / 7.35 |    8.26 |       837 |           766 |       714 |
| B1  |      1.61 / 16.66 |    8.43 |       916 |           750 |       727 |
| B2  |      4.05 / 79.14 |    7.43 |       855 |           828 |       725 |
| A2  |       1.53 / 2.54 |    7.56 |       881 |           797 |       721 |

CPU and elapsed time changed direction between pairs. The local server process also changed during the first pair.
Takt dropped the hook but retained the fireball ownership and TNT knockback test

### Dense entity sections

In sections with at least 128 entities, `mixin.tnt.targets` sampled eight entries to estimate how much space to
reserve for results. Minecraft still filtered every entity

| Run | Reserve | First s | Repeat ms | Repeat CPU ms | Repeat MB |
| --- | ------- | ------: | --------: | ------------: | --------: |
| A1  | Off     |   10.43 |     1,158 |         1,063 |       724 |
| B1  | On      |   11.25 |     1,812 |         1,078 |       626 |
| B2  | On      |   10.65 |     1,260 |         1,078 |       681 |
| A2  | Off     |   11.88 |     2,679 |         1,125 |       777 |

| Run |   TPS |  p95 / p99 / max ms | CPU ms/tick | kB/tick |
| --- | ----: | ------------------: | ----------: | ------: |
| A1  | 1,796 | 1.29 / 2.66 / 59.16 |        0.37 |   128.1 |
| B1  | 1,760 | 1.33 / 4.79 / 73.89 |        0.31 |   126.9 |
| B2  | 2,144 | 1.21 / 3.63 / 20.65 |        0.31 |   128.4 |
| A2  | 2,474 | 1.17 / 1.99 / 14.41 |        0.33 |   133.6 |

Reservation saved 98 and 96 MB on repeat but showed no consistent speedup. Wave p99 rose in both pairs for unclear
reasons. Reservation stays off by default

### Rejecting TNT stacks

In sections with at least 128 entities, `mixin.tnt.stacks` groups ordinary TNT boxes into one bounding box. Queries
outside it check up to 16 other entries in encounter order. Incomplete coverage, moved charges or custom TNT boxes
force a full scan

The test left target reservation off

| Run | Skip | First s | Repeat ms | Repeat CPU ms | Repeat MB |
| --- | ---- | ------: | --------: | ------------: | --------: |
| A1  | Off  |   25.16 |     1,754 |         1,219 |       718 |
| B1  | On   |   13.28 |     2,017 |         1,109 |       722 |
| B2  | On   |   16.54 |     1,484 |         1,047 |       776 |
| A2  | Off  |   13.06 |     1,489 |         1,125 |       725 |

| Run |   TPS |   p95 / p99 / max ms | CPU ms/tick | kB/tick |
| --- | ----: | -------------------: | ----------: | ------: |
| A1  |   975 | 3.11 / 15.47 / 38.44 |       0.326 |   121.2 |
| B1  | 1,976 |  1.58 / 3.07 / 17.97 |       0.371 |   129.2 |
| B2  |   870 | 2.36 / 17.04 / 89.18 |       0.352 |   127.0 |
| A2  | 1,361 |  1.75 / 6.86 / 73.65 |       0.306 |   122.2 |

Skipping stacks nearly halved box checks and cut repeat CPU time by 9.0% and 6.9%. Small waves used more CPU and
allocated more even though 13 charges fall below the threshold

### Full hits and small waves

The probe grouped 120 waves by tick type with stack rejection off (A) and on (B). Totals are in millions of server
cycles and MB

| Ticks          | A cycles | B cycles |   A MB |   B MB |
| -------------- | -------: | -------: | -----: | -----: |
| 120 setup      |      489 |      408 |  67.17 |  64.83 |
| 120 explosions |      707 |      695 |  48.97 |  44.95 |
| 2,160 other    |    1,959 |    1,720 | 165.95 | 157.30 |

The increase didn't recur. Most of the cycle difference came from ticks outside setup and explosions

When a query overlaps every charge, Takt skips individual TNT box checks but preserves iterator order and early
termination. If a callback moves a later charge, individual checks resume without repeating callbacks

The combined patch ran against a full scan without target reservation or diagnostic probes

| Run | Stacks | First s | First CPU ms | Repeat ms | Repeat CPU ms | Repeat MB |
| --- | ------ | ------: | -----------: | --------: | ------------: | --------: |
| A1  | Off    |   12.76 |        1,438 |     1,950 |         1,016 |       773 |
| B1  | On     |   12.63 |        1,500 |     1,244 |           984 |       774 |
| B2  | On     |   12.78 |        1,828 |     1,518 |           969 |       718 |
| A2  | Off    |   15.39 |        1,641 |     1,459 |         1,000 |       767 |

| Run |   TPS |   p95 / p99 / max ms | CPU ms/tick | kB/tick |
| --- | ----: | -------------------: | ----------: | ------: |
| A1  | 1,951 |  1.43 / 3.01 / 31.94 |       0.358 |   128.8 |
| B1  | 1,174 | 2.27 / 10.45 / 39.11 |       0.286 |   121.1 |
| B2  | 2,524 |  1.05 / 2.54 / 20.59 |       0.254 |   120.8 |
| A2  | 1,240 |  2.09 / 9.49 / 25.31 |       0.430 |   132.8 |

The patch cut box reads from 18,293,094 to 888,249 per burst. Repeats used slightly less CPU but first bursts used
more. The patch stayed opt-in pending a separate measurement of chunk work

### Cold bursts and stack bounds

One JVM ran the original stack loop without JFR. Timings don't overlap. Chunk calls include server work during waits

| Scope                    | First M cycles | Repeat M cycles | First ms | Repeat ms |
| ------------------------ | -------------: | --------------: | -------: | --------: |
| Stack bounds, once       |          33.97 |           33.41 |     8.20 |      7.98 |
| Target lookup less build |         742.11 |          414.94 |   179.96 |    100.91 |
| Damage less lookup       |       2,893.15 |        2,077.50 |   727.61 |    609.38 |
| Blocking chunk calls     |         441.39 |          241.27 | 7,014.79 |    114.30 |

Chunk work accounted for 200 million of the first burst's 937 million extra cycles. Building the bounds added less
than one million

HotSpot deoptimized `TntStack.visitCharges` when a query missed a golem box. Splitting the loop avoided that spike
in JFR and cut first-burst lookup from 1,064 million to 708 million cycles

The full stack feature ran against a full scan without probes or JFR

| Run | Stacks | First s | CPU ms | Repeat s | CPU ms | Wave p99 ms |
| --- | ------ | ------: | -----: | -------: | -----: | ----------: |
| A1  | Off    |   10.44 |  1,406 |     1.03 |    922 |        1.99 |
| B1  | On     |    8.80 |  1,531 |     2.05 |  1,172 |        1.41 |
| B2  | On     |   40.43 |  1,656 |     7.57 |  2,047 |        9.38 |
| A2  | Off    |   13.95 |  1,391 |     1.05 |    984 |        1.69 |

Server CPU time rose in both orders, even on repeat. B2 already had the slowest setup tick before the first dense
stack, so the measurements couldn't tie that outlier to the stack loop

### Single vs split stack loop

A checked entity types throughout a full hit. B stopped after the last non-TNT entry. Only the two-explosion replay
checked hit and push order

| Run | Loop   | First ms | CPU ms | First MB | Repeat ms | CPU ms | Repeat MB |
| --- | ------ | -------: | -----: | -------: | --------: | -----: | --------: |
| A1  | Single |    6,655 |  1,141 |      912 |       877 |    766 |       794 |
| B1  | Split  |    6,868 |  1,078 |      868 |       744 |    688 |       769 |
| B2  | Split  |    6,789 |  1,109 |      819 |       838 |    766 |       727 |
| A2  | Single |    6,766 |  1,078 |      832 |       847 |    734 |       776 |

| Run | Wave CPU ms/tick | kB/tick | p99 / max ms |
| --- | ---------------: | ------: | -----------: |
| A1  |            0.247 |   132.3 |  1.26 / 1.92 |
| B1  |            0.247 |   129.2 |  1.18 / 2.36 |
| B2  |            0.260 |   130.1 | 1.25 / 12.45 |
| A2  |            0.267 |   130.8 |  1.29 / 2.68 |

Takt uses the split loop, which saved 25 and 49 MB on repeat. CPU time changed direction between pairs. These runs
predate velocity sharing in `mixin.tnt.stacks`

## Block rays and chunk reads

Both shortcuts require the damage calculator to reference the TNT that exploded. A different entity can change
resistance, even for obsidian

Takt marks obsidian and bedrock in a 512-byte mask and falls back for other blocks or missing chunks. The standalone
tracer preserves air positions in order. With Lithium, Takt can skip traversal only when Lithium discards both air
positions and their count

The adapter must track both Lithium setters. Calling `lithium$setSkipAir` again restored counting in Lithium, but
Takt returned zero against Lithium's 1,155 GameTest hits

Times in ms per tick compare `mixin.tnt.rays` and its adapter off / on. The probe added overhead to each Lithium
chunk read

|    TNT | With Lithium and VMP | Without either mod |
| -----: | -------------------: | -----------------: |
|    100 |        35.89 / 23.81 |      86.77 / 51.22 |
|    500 |      167.97 / 127.99 |    522.98 / 248.85 |
|  1,000 |      380.70 / 211.48 |   1031.43 / 380.60 |
| 10,000 |  10,185.36 / 7724.77 |           Untested |
| Repeat |    3665.21 / 1175.63 |           Untested |

At 10,000 TNT, the patch cut Lithium chunk reads from 2,152,795 to 44,758

### First ray into a cold chunk

The [first requests](worldgen.md#cold-chunk-requests) for 99 missing chunks took 5.78 s of the 7.56 s burst.
Lithium's last-chunk cache can't serve those reads. With air hits disabled, the test tracked when a
stronger ray needed each chunk

| First stronger read in the chunk | Chunks |
| -------------------------------- | -----: |
| First request                    |     58 |
| Later ray in the same explosion  |     20 |
| Later explosion                  |     19 |
| None observed                    |      2 |

Takt still loads the chunks. Treating them as air could skip solid blocks.
The only two chunks with no stronger ray cost 0.2% of the burst.
See [generation and structure loading](worldgen.md#work-behind-the-waits)

## Block drops

Explosion stacks fill at 16, but Minecraft can still copy a full stack to transfer zero items. Takt rejects those
merges and uses a cursor per explosion to skip full stacks at the front. Spawning starts at zero

With 12 TNT and 628 Netherrack blocks, the guard cut merge attempts from 3,062 to 585. The cursor helped most with
many drops of one type. Grouping won with eight types and the guard alone was faster at 27 inputs

### Empty and single-stack drops

The [drop probe](../benchmarks/README.md#explosion-drops) compared the existing cursor (A) with a shared empty
iterator and direct calls for short lists (B). Empty interactions had no blocks to process

| Run |   TPS | CPU µs/tick |  B/tick | p95 ms | p99 ms | Max ms |
| --- | ----: | ----------: | ------: | -----: | -----: | -----: |
| 1 A | 3,480 |       240.9 | 122,021 |  0.951 |  1.081 |  1.450 |
| 1 B | 3,173 |       260.4 | 122,515 |  1.048 |  1.220 |  1.770 |
| 2 B | 3,091 |       266.9 | 122,998 |  1.021 |  1.208 | 20.046 |
| 2 A | 3,431 |       227.9 | 118,286 |  1.016 |  1.135 |  2.106 |

Collecting 240 single stacks saved less time than it took to spawn one item. Both pairs lost throughput and
allocated more overall. Some delays fell outside explosions. Takt uses the existing cursor

## Repeated explosions and large bursts

Each [TNT scenario](../benchmarks/README.md#tnt-explosions) ran 120 waves and two large bursts with visibility and
damage combined (A) or split (B)

| Run | Wave TPS | p99 ms | Explosion median ms | First burst ms | Repeat ms |
| --- | -------: | -----: | ------------------: | -------------: | --------: |
| A1  |  2479.41 |   1.84 |                1.31 |        7971.74 |   1412.18 |
| B1  |  2372.08 |   2.16 |                1.37 |        7717.40 |   1303.19 |
| B2  |  2313.21 |   2.00 |                1.35 |        7521.55 |    875.16 |
| A2  |  2671.26 |   1.60 |                1.17 |        7883.20 |   1161.73 |

Splitting the patches reduced wave throughput but shortened both large repeats. All eight timed bursts hit the older
pack's command limit, so timings exclude discarded commands

## Incendium command limit

Minecraft stopped Incendium's command chain at 65,536 operations, delaying initialization. All 12,000 charges still
exploded in one tick, so the limit doesn't explain the live server's exact count of 10,000

The local Incendium fork excludes TNT from the general clock and initializes the blacksmith's charge when thrown.
Takt leaves the command limit alone

## Small TNT waves

One JVM ran 120 waves of 13 TNT per combination in both orders

| Median explosion tick | Plain list | Drop cursor |
| --------------------- | ---------: | ----------: |
| Vanilla visibility    |   1.284 ms |    1.204 ms |
| Takt visibility scan  |   1.287 ms |    1.235 ms |

Before the [floor check](#stacked-tnt-on-a-full-block), every visibility scan fell back to Minecraft. Neither
visibility nor the drop cursor explained the earlier 60 to 180 µs increase

## Accumulation in a lazy chunk

In a Nether chunk where blocks ticked but entities didn't, the minecart stopped and its plate stayed powered through
a reload. The plate and repeater switched back on after a manual reset when entity ticking resumed. Automatic
rearming remains unverified

A tunnel bore produced one TNT every eight ticks without Takt (A) and with Takt (B). The stack grew from 900 to
1,200 charges during measurement. The sampled fuse stayed at 80

| Run |     TPS | p99 / max ms | CPU ms/tick | kB/tick |
| --- | ------: | -----------: | ----------: | ------: |
| A1  |  998.86 | 2.52 / 34.24 |       0.859 |   1,241 |
| B1  | 1229.69 |  1.65 / 6.28 |       0.736 |   1,008 |
| B2  | 1213.76 | 2.14 / 14.49 |       0.742 |     973 |
| A2  | 1176.09 |  1.64 / 6.15 |       0.794 |   1,224 |

Takt allocated about a fifth less per tick. Throughput rose in both pairs, but p99 and maximum tick time rose in the
reverse pair. These results cover the whole mod

## Chunk activation

After entity ticking resumed, 1,200 charges exploded on tick 78 without Takt (A) and with Takt (B).
Times are in ms. Rays include chunk reads and blocks include drops

| Run | Whole tick |    Rays | Entities | Blocks |
| --- | ---------: | ------: | -------: | -----: |
| A1  |  10,418.91 | 9592.35 |   681.95 |   7.10 |
| B1  |   8,547.53 | 8167.34 |   243.95 |  10.31 |
| B2  |  10,486.55 | 9938.75 |   330.81 |   8.61 |
| A2  |   9,478.66 | 8749.47 |   598.29 |   4.40 |

Fewer visibility checks had no consistent effect on tick time. Most of the wait came from
[51 chunk promotions](worldgen.md#cold-chunk-requests). Drop velocity varied with initial motion.
Push counts and damage also varied between control runs
