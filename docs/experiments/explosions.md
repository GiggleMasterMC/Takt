# TNT explosions

[Experiments](../README.md#experiments) | [TNT test setup](../benchmarks/README.md#tnt-explosions)

The measurements below use the current [TNT keys](../server.md#tnt-settings) for earlier builds too

## Visibility between charges

`mixin.tnt.visibility` defaults to on. For each TNT target, check the live sections from the center to the
target box, including both endpoints. In nonempty sections, inspect only the intersecting cells. Missing chunks
and obstacles require the original raycast. [Stacked TNT](#stacked-tnt-on-a-full-block) can touch the top of
a full block. Read the floor again for each target because a hit callback can change it

### Allocation profiles

In four saved full-pack JFRs, `mixin.tnt.visibility` was off. The server thread allocated 14.19 GB twice
and 18.56 GB twice on the second 10,000 TNT burst. Both groups included a run with `mixin.tnt.damage`
enabled and one with it disabled

Lithium 0.26.6 reuses the clip context in `getSeenPercent`. Each ray still visits blocks in `traverseBlocks`.
In the transformed `BlockStateBase.getCollisionShape`, Mixin constructs a `CallbackInfoReturnable` before
Polymer Core 0.18.8 checks whether it handles that block. JFR attributed about 4.42 and 4.64 GB to this
allocation in the two expensive repeats. Both stacks went through compiled code. The recordings lack
inlining decisions, so we can't tell why those two JVMs kept the allocation

The air check skips that entire call chain. Read each chunk once per target, check the section's air flag
and scan the clipped cells only if needed. Pass integer bounds through the scan. Both temporary `BlockPos`
objects showed up in JFR when the scan took object arguments

With Lithium and Polymer in the full pack, the intermediate single-pass scan cut repeat-burst server
allocations from 14.19 GB to 1.13 GB in A/B and from 14.19 GB to 1.07 GB in B/A. Both controls landed in
the cheaper group. That comparison measures the whole toggle. The intermediate scan still passed two
positions per target and raised small-wave p99 from 2.04 to 2.52 ms and 2.17 to 2.35 ms

### Integer bounds

We then kept visibility enabled and compared the original shortcut (A) with the single-pass integer scan (B).
Each fresh JVM ran 7,200 warm-up ticks and 2,400 measured ticks with JFR. Each sample completed 120 waves,
1,440 piston pushes and 1,560 explosions. The isolated replay matched hit and push order, damage, block
changes, drops and the next RNG draw

| Run | Wave CPU ms/tick | p99 / max ms | First burst s | Repeat s | Repeat CPU s | Repeat GB |
| --- | ---------------: | -----------: | ------------: | -------: | -----------: | --------: |
| A1  |             0.33 | 3.10 / 60.33 |          9.78 |     1.58 |         1.25 |     0.727 |
| B1  |             0.27 | 1.63 / 20.57 |          7.66 |     0.97 |         0.95 |     0.741 |
| B2  |             0.27 | 1.47 / 18.98 |          7.57 |     1.09 |         1.00 |     0.717 |
| A2  |             0.32 |  2.00 / 3.25 |          7.77 |     1.10 |         1.00 |     0.727 |

CPU and allocations cover the server thread. Each burst detonated 10,000 TNT in one tick. Wave p99 and CPU
fell in both pairs. JFR recorded 19.56 and 17.80 ms GC pauses inside the two B maxima. The repeat burst
tied on CPU in B/A and allocations went in opposite directions

### Final visibility toggle

We compared the integer scan off (A) and on (B) in the full pack with Lithium and Polymer. Damage
skipping stayed off. Each fresh JVM ran 7,200 warm-up ticks and 2,400 measured ticks with JFR, without
large bursts. A local server and client were running throughout

| Run | Server CPU ms/tick | Server kB/tick | p99 ms | Max ms | Blast median ms |
| --- | -----------------: | -------------: | -----: | -----: | --------------: |
| A1  |              0.280 |          137.2 |  1.316 |   1.95 |           1.239 |
| B1  |              0.293 |          138.4 |  1.401 |   2.30 |           1.297 |
| B2  |              0.280 |          136.0 |  1.490 |  10.09 |           1.315 |
| A2  |              0.260 |          134.3 |  1.476 |  25.77 |           1.313 |

Each window passed 120 drop checks, 1,440 pushes and 1,560 explosions. The separate replay matched ordered
hits and pushes, damage, world state, drops and the next RNG draw. We inferred blast ticks from the 20-tick
cycle and eight-tick fuse. Their median rose by 58 µs in A/B and 2 µs in B/A

Outside setup and blast ticks, B spent another 32 and 67 ms per window. B2's worst tick fell on setup.
One server sample caught `ServerChunkCache.addEntity` during tracking. A2's worst tick overlapped an
18.81 ms GC pause. Two extra windows per JVM reversed the p99 result in the first extra window of both
pairs. Server CPU and p99 rose in both main comparisons. The default favors the allocation savings
in large bursts. Set `mixin.tnt.visibility=false` to skip the scan

### CPU cost of 13 TNT

We repeated the visibility toggle with the [wave probe](../benchmarks/README.md#small-tnt-waves).
The full pack included Lithium 0.26.6 and Polymer Core 0.18.8. Each fresh JVM ran 7,200 warm-up ticks
and 2,400 measured sprint ticks with JFR. A disabled the scan, B enabled it. Damage skipping stayed off

The probe counted 120 setup ticks, 120 blast ticks and 2,160 other ticks per run. Each row gives millions of
server thread cycles per group. CPU covers the whole window in ms, including work between ticks

| Run | Setup | Blast | Other |    CPU |   TPS | p95 ms | p99 ms | Max ms | B/tick |
| --- | ----: | ----: | ----: | -----: | ----: | -----: | -----: | -----: | -----: |
| A1  | 423.1 | 709.0 | 1,681 | 765.63 | 2,556 |  1.185 |  1.742 |  29.26 | 135400 |
| B1  | 380.8 | 683.5 | 1,529 | 687.50 | 2,830 |  1.151 |  1.607 |  24.06 | 137009 |
| B2  | 427.8 | 714.4 | 1,690 | 765.63 | 2,650 |  1.249 |  1.610 |  33.27 | 137177 |
| A2  | 409.0 | 691.1 | 1,575 | 703.13 | 2,853 |  1.257 |  1.494 |   7.68 | 137960 |

CPU fell by 78 ms in A/B and rose by 63 ms in B/A. Other ticks accounted for 115 of the 157 million
extra cycles in B/A. The visibility hook only ran on blast ticks. GC overlapped the first three maxima
for 25.56, 19.25 and 31.91 ms. A2 peaked between setup and detonation

All 7,920 TNT targets per run reached `getSeenPercent`, even with the scan enabled. The 12 stacked charges
produce 66 pairs per wave. At Y 208 the scan includes the obsidian at Y 207 because of the ray margin.
Lithium reuses the clip context but still traverses 27 rays per pair

### Stacked TNT on a full block

For a charge sitting exactly on a block boundary, check whether its box and the blast center fit inside
the same air cell. Keep a margin on the sides and top. The center must be above the floor. Every ray from
the bottom face points up, so extending the traversal into a full cube below cannot produce a hit

Check the floor's collider with the target's collision context. Accept air or a static unit cube.
Fences, dynamic shapes, missing chunks and obstructions fall back to Minecraft. The GameTests check
vanilla exposure, the downward impulse, a protruding fence, glass, an edge and a center below the floor

We kept visibility enabled in both builds and toggled only the floor check (B) with the same pack and
tick counts. An initial probe counted targets inside the skipped call. We moved it before the shortcut
and repeated both orders. All four runs counted 66 TNT targets per wave. Calls to `getSeenPercent`
fell from 7,920 to zero per run, saving 213,840 rays. All 120 drop checks, 1,440 pushes and 1,560 blasts
matched. The separate replay matched hits, damage, pushes, blocks, drops and the next RNG draw

Blast time is the median of 120 ticks. Cycles sum those ticks on the server thread in millions.
Allocation is the mean per blast tick in decimal kB. The other columns cover all 2,400 ticks

| Run | Blast ms | Cycles | Alloc kB | CPU ms |   TPS | p95 ms | p99 ms | Max ms |
| --- | -------: | -----: | -------: | -----: | ----: | -----: | -----: | -----: |
| A1  |    1.321 |  670.0 |    514.3 | 656.25 | 2,987 |  1.212 |  1.504 |   5.11 |
| B1  |    1.185 |  621.3 |    377.7 | 656.25 | 3,074 |  1.083 |  1.357 |   2.20 |
| B2  |    1.280 |  663.0 |    372.2 | 734.38 | 2,845 |  1.150 |  1.505 |   5.84 |
| A2  |    1.423 |  728.7 |    533.5 | 750.00 | 2,617 |  1.258 |  1.663 |   4.08 |

Median blast time fell 10.3% and 10.0%. The server thread allocated 16.4 and 19.4 MB less across blast ticks.
Whole-window CPU tied in A/B and fell by one Windows counter step in B/A. B2's 5.84 ms peak took 6.23 million
cycles. Twenty other blast ticks used more cycles. JFR showed no overlapping GC pause and did not identify
the cause of the delay

### Earlier visibility tests

We tested the original single-section shortcut in the [full pack](../benchmarks/mod-versions.md#full-pack).
Each burst used 49 positions, glass obstacles, three golems, fixed IDs and seeds, zero motion and no drops.
We warmed each JVM with 20 TNT. Times include the probe and cover one tick per size

|   TNT | Checks off / on | Visibility ms off / on | Tick ms off / on |
| ----: | --------------: | ---------------------: | ---------------: |
|   100 |     4,172 / 282 |           31.51 / 6.24 |   164.86 / 76.60 |
|   500 |    65,542 / 977 |         306.38 / 20.34 | 886.90 / 1267.16 |
| 1,000 | 233,126 / 1,808 |         645.00 / 21.76 | 1306.44 / 627.94 |

All 302,840 ordered hit records matched byte for byte, including damage, push and resulting velocity.
At 500 TNT the rest of the tick grew from 466 to 967 ms. Checking across sections cut visibility calls
from 100,606 to 2,289 in a separate repeat with 10,000 TNT. Hit order, block order and the next RNG draw matched

## Damage and knockback

`mixin.tnt.damage` is on by default. Takt skips damage between ordinary primed TNT charges with the standard
calculator and still applies knockback. If Takt detects a modified damage path during mixin application,
it keeps the installed callbacks. Set `mixin.tnt.damage=false` to force those calls

With 10,000 TNT in loaded chunks, mean tick time fell from 645.6 to 579.6 ms across 12 bursts per setting.
Each burst skipped 7,381,598 TNT damage calls and kept 2,289 other calls and 7,383,887 pushes.
With 13 TNT, p99 rose from 1.100 to 1.247 ms. Two instrumented pairs did not reproduce that increase

With visibility enabled, we alternated four 10,000 TNT bursts in one JVM after a warm-up burst.
Server CPU from the first blast through level tick end fell from 4.75 to 3.70 s and 4.08 to 3.67 s.
Block ray time varied from 2.34 to 6.37 s. The probe adds overhead

Keep distance checks in hit order. An earlier hit can move a later target. Only 376 of 7,383,887 pushes
repeated the preceding direction input. Reusing the normalized distance for TNT raised entity time from
971 to 1,001 ms and 847 to 941 ms. Reusing distance for damage at 1,000 TNT also gave no consistent gain

### HotSpot inlining in hurtEntities

For large TNT stacks only. On Temurin 25.0.5.1 the [optional C2 profile](hurt-entities.json) reduced loaded
burst time by 22%. The 13-TNT waves used 7% more server CPU. Leave it off for mixed workloads

Each loaded burst reached 7,381,598 TNT targets. One temporary `Vec3` per target costs 295 MB.
JFR sampled allocations in `subtract`, `normalize` and `scale` when C2 spent its inlining budget on the
entity query or item damage. The profile keeps five calls out of the compiled body of `hurtEntities`.
All five still run. With the profile, the samples showed the new velocity stored by `Entity.push`
and none of the three intermediate vectors

Use the following JVM options before `-jar` from the repo root, or supply an absolute path to the JSON.
Remove both options to return to the JVM defaults. Takt never loads the file itself

```text
-XX:+UnlockDiagnosticVMOptions -XX:CompilerDirectivesFile=docs/experiments/hurt-entities.json
```

Same 153-JAR pack and all seven TNT switches in both variants. A used HotSpot defaults for inlining.
B loaded the profile. Each order includes six loaded bursts per variant after separate first bursts.
CPU and decimal MB cover the server thread. Times in ms

| Order | Tick A/B | CPU A/B |   MB A/B |  Max A/B |
| ----- | -------: | ------: | -------: | -------: |
| ABBA  |  892/687 | 833/661 | 1265/671 | 1048/731 |
| BAAB  |  911/715 | 786/680 | 1091/674 | 1121/810 |

Across both orders the first burst averaged 7.92 vs 7.47 s. In the 12,000 measured ticks after 40,800
warm-up ticks, p99 rose from 0.739 to 0.783 ms. The untimed replay matched ordered hits and pushes,
block changes, drops and RNG. Recheck the method names and inlining decisions after JVM or mod changes

### Damage with visibility enabled

We toggled damage in the full pack with Lithium 0.26.6, Polymer 0.18.8, Carpet and C2ME. Each JVM used
three pinned cores and a 4 GB heap. A local server and SMP client shared the machine. Client CPU during
the wave samples ranged from 0.26 to 6.90 cores, so we excluded those wave timings from the decision

| Damage | First s | Ray waits s | Repeat s | Repeat CPU s | Repeat MB |
| ------ | ------: | ----------: | -------: | -----------: | --------: |
| Off    |    8.18 |        5.57 |     1.04 |         0.95 |       771 |
| On     |   10.16 |        7.08 |     1.44 |         1.13 |       720 |
| On     |    7.96 |        5.17 |     1.11 |         1.00 |       719 |
| Off    |    6.90 |        1.10 |     0.95 |         0.91 |       721 |

Each burst detonated 10,000 TNT. CPU and allocations cover the server thread. Ray waits sum the recorded
JFR park events under Lithium's `traverseBlock` through C2ME's `getChunkBlocking` hook. Short waits below
the recording threshold are missing. The slowest burst spent 7.08 s parked here and 1.52 s on CPU.
The same call path accounted for just 12 ms of recorded waits on the repeat

With damage off, `doTeamsAllowDamage` looks up both teams before `hurtServer` returns false for primed TNT.
Enabling the shortcut removed those lookups for TNT pairs. Neither repeat used less CPU with it enabled

### Team lookups and visibility

In the transformed `Entity.doTeamsAllowDamage`, Minecraft reads both teams before returning true
for an unteamed source. With `mixin.tnt.teams`, skip only the second read for two plain primed
TNT entities. Check the source again on each hit. A GameTest joins the source to the targets' team
on the first hit. The second charge keeps its knockback and friendly fire rules prevent the damage

Each 10,000 TNT burst made 7,383,887 team checks. All 7,381,598 TNT pairs had an unteamed source
on a scoreboard with teams. That leaves 7,386,176 reads instead of 14,767,774. The 2,289 other checks
still read both teams. Leave damage callbacks enabled when measuring this change. The separate
`mixin.tnt.damage` option already skips the whole check for standard TNT pairs

Takt proved full exposure for all 7,381,598 TNT targets without a raycast. Of 7,469,916 section visits,
only 9,999 reached the block scan, with 79,992 block reads. Keep the live air check. An earlier push
can place a wall before the next target

We toggled only the team hook in the 153-JAR pack with Lithium 0.26.6, Polymer 0.18.8, Carpet and C2ME.
Each fresh JVM ran 7,200 warm-up ticks, 2,400 measured sprint ticks and two 10,000 TNT bursts.
The controlled replay matched hits, pushes, blocks, drops and RNG. Each sample had 120 waves,
1,440 pushes and 1,560 explosions. CPU and allocations cover the server thread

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

`mixin.tnt.teams` defaults to on. First-burst server CPU fell by 24% and 26%. Repeat CPU fell
by 18% and 4%, though both repeats allocated more. The client shared the machine. By wave offset
the two B maxima fell on setup, outside the team check. Blast maxima also rose in both pairs.
Set `mixin.tnt.teams=false` to restore both team reads

### Team checks in 13-TNT waves

MixinExtras 0.5.5 passes the source team to `@WrapOperation` through a `LocalRefImpl`. We checked
the transformed `Entity` and counted thread allocations across each call after 360 warm-up waves.
All 7,920 plain TNT pairs still allocated 24 bytes each, or 1,584 bytes per wave. A cancellable
`@Inject` at the second getter removed the reference but allocated a `CallbackInfoReturnable` instead.
Both versions used 190,080 bytes for those pairs. Keep the wrapper so other hooks can chain

We then toggled the existing wrapper on CPUs 8, 12 and 14 with the same pack and tick counts.
Each JVM ran 120 measured waves without the large bursts. The replay matched. The probe timed team
calls inside `hurtEntities` and counted allocations around each call. Use these numbers for attribution.
The last column sums team time in the longest blast tick of each run

| Run | Hook | CPU ms/tick | kB/tick | p99 / max ms | Blast median / max ms | Teams µs |
| --- | ---- | ----------: | ------: | -----------: | --------------------: | -------: |
| A1  | Off  |       0.306 |   132.6 |  1.40 / 3.33 |           1.34 / 3.06 |      4.0 |
| B1  | On   |       0.280 |   130.8 |  1.37 / 2.47 |           1.23 / 1.72 |      5.2 |
| B2  | On   |       0.299 |   129.6 |  1.80 / 6.46 |           1.33 / 5.81 |      9.5 |
| A2  | Off  |       0.286 |   131.5 |  1.38 / 8.39 |           1.27 / 2.12 |      3.3 |

Both B maxima occurred while spawning 13 charges, seven ticks before detonation. The slowest B2
blast spent 3.91 ms inside `explode` outside ray calculation, entity damage and block interaction.
That remainder also reached 1.87 ms in A1. B2 took 4.4 times the median blast time but used only
1.45 times the server cycles. The probe can't separate waiting from game events or mod hooks there

### Projectile tag after knockback

Minecraft tests `REDIRECTABLE_PROJECTILE` before checking `instanceof Projectile`. We tried skipping
the tag lookup for plain TNT pairs. Both builds had damage and visibility enabled. The tag lookup dropped
from 25 and 31 server-thread samples to zero in the repeat bursts. Entity queries still accounted for
48 to 62 samples per repeat, mostly in `EntitySection.getEntities`

| Run | Wave p99 / max ms | First s | Repeat ms | Repeat CPU ms | Repeat MB |
| --- | ----------------: | ------: | --------: | ------------: | --------: |
| A1  |       1.69 / 7.35 |    8.26 |       837 |           766 |       714 |
| B1  |      1.61 / 16.66 |    8.43 |       916 |           750 |       727 |
| B2  |      4.05 / 79.14 |    7.43 |       855 |           828 |       725 |
| A2  |       1.53 / 2.54 |    7.56 |       881 |           797 |       721 |

A used the existing code. B skipped the tag check. The local server process changed during the first pair.
Each JVM ran 7,200 warm-up ticks and 2,400 measured ticks before the bursts. Both replays matched hit
and push order, damage, blocks, drops and RNG. CPU and elapsed time changed direction between pairs.
We dropped the hook and kept the fireball ownership and TNT knockback test

### Dense entity sections

Lithium 0.26.6 skips empty and inaccessible sections. The untyped query in `EntitySection.getEntities`
still checks each bounding box. In one 10,000 TNT burst, 2,326 queries reached a nonempty section.
Minecraft checked 18,293,094 boxes and collected 9,244,599 targets. Of those queries, 1,110 checked
at least 100 boxes each and returned fewer than five targets, just 288 between them

We sampled the first eight entries in sections with at least 128 entities. With four TNT centers inside
the box, we reserved up to 16,384 slots in the empty result list. Minecraft still filtered every entity.
The query probe recorded 140 MB vs 45 MB allocated on the server thread in both bursts. Ordered hashes
matched for targets, 7,383,887 damage calls and 7,383,887 pushes, including the resulting velocities

We toggled only `mixin.tnt.targets` in the full pack (153 JARs, Lithium and VMP). Each fresh JVM
ran 7,200 warm-up and 2,400 measured sprint ticks on three pinned cores, then two 10,000 TNT bursts.
The timed runs omitted the query probe. The separate replay matched hits, pushes, blocks, drops and RNG

| Run | Reserve | First s | Repeat ms | Repeat CPU ms | Repeat MB |
| --- | ------- | ------: | --------: | ------------: | --------: |
| A1  | Off     |   10.43 |     1,158 |         1,063 |       724 |
| B1  | On      |   11.25 |     1,812 |         1,078 |       626 |
| B2  | On      |   10.65 |     1,260 |         1,078 |       681 |
| A2  | Off     |   11.88 |     2,679 |         1,125 |       777 |

CPU and allocations cover the server thread. Each measured sprint ran 120 waves of 13 TNT

| Run |   TPS |  p95 / p99 / max ms | CPU ms/tick | kB/tick |
| --- | ----: | ------------------: | ----------: | ------: |
| A1  | 1,796 | 1.29 / 2.66 / 59.16 |        0.37 |   128.1 |
| B1  | 1,760 | 1.33 / 4.79 / 73.89 |        0.31 |   126.9 |
| B2  | 2,144 | 1.21 / 3.63 / 20.65 |        0.31 |   128.4 |
| A2  | 2,474 | 1.17 / 1.99 / 14.41 |        0.33 |   133.6 |

Keep the option off by default. Repeat bursts saved 98 and 96 MB, but CPU and elapsed time changed
direction. Wave p99 rose in both pairs. Only 5 and 7 of the 24 slowest ticks in B fell on the usual
blast offset. The client shared the machine. We could not attribute those spikes to the patch

### Rejecting TNT stacks

Lithium 0.26.6 still iterates the entities inside a nonempty section. On the first TNT blast query in
a section with at least 128 entities, Takt takes the union of the ordinary TNT boxes. It keeps up to
16 other entries in encounter order. A query outside the union checks just those entries if the counts
still cover the whole section. Partial builds and custom TNT boxes fall back to the full iterator

`PrimedTnt.tick` moves the charge, removes it and then explodes. A box write detaches the charge once.
The count mismatch forces a full scan until the moved charge leaves. Removing it restores coverage
without expanding the bounds to include its last movement. New entries also force the full scan.
Removing a stationary charge leaves a conservative upper bound

In the diagnostic run, 999 sparse queries missed everything and 111 hit only golems. The section loop
checked 3,330 boxes instead of 8,648,923 for those queries. Across the whole burst it checked 9,647,501
instead of 18,293,094. Building the bounds read another 9,999 TNT boxes once. Both bursts returned
9,244,599 targets. Ordered hashes matched for targets, damage amounts and outcomes, impulses and velocities

We toggled only `mixin.tnt.stacks` in the same 153-JAR setup, with target reservation off.
Each fresh JVM ran 7,200 warm-up ticks, 2,400 measured sprint ticks and two 10,000 TNT bursts.
The separate replay matched hits, pushes, blocks, drops and RNG. CPU and allocations cover the server thread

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

Repeat CPU fell by 9.0% and 6.9%. Elapsed time rose by 263 ms in A/B and fell by 5 ms in B/A.
The client used several cores during the runs. Each sprint completed 120 waves of 13 TNT below the
stack threshold. Both pairs spent more CPU and allocated more per wave tick

### Full hits and small waves

The wave probe split the previous build by tick type. Over 120 waves we measured these totals in
millions of server thread cycles and MB. A disabled stack rejection and B enabled it

| Ticks          | A cycles | B cycles |   A MB |   B MB |
| -------------- | -------: | -------: | -----: | -----: |
| 120 setup      |      489 |      408 |  67.17 |  64.83 |
| 120 explosions |      707 |      695 |  48.97 |  44.95 |
| 2,160 other    |    1,959 |    1,720 | 165.95 | 157.30 |

This pair failed to reproduce the earlier increase. Most of the cycle difference came from other ticks.
We replaced the copy of the explosion box with direct construction. The box write hook passes a null
callback in the transformed method. It must still detach moved charges, even inside the same section

For each axis we also record the largest lower face and the smallest upper face of the TNT boxes.
If the query extends strictly past both, every charge overlaps on that axis. All three axes must pass.
Visit the original iterator in order, test other entities individually and honor early termination.
If a callback moves a later charge, resume individual checks without repeating callbacks

In each 10,000 TNT burst, 1,107 queries hit every charge and saved 8,769,251 more box reads.
Including the 9,999 reads to build the bounds, the count fell from 18,293,094 to 888,249.
Both bursts matched the baseline's 9,244,599 targets and ordered damage and push hashes

We toggled the combined patch against the full scan in the same 153-JAR pack. Target reservation stayed
off. Four fresh JVMs ran 7,200 warm-up ticks, 2,400 measured sprint ticks and two 10,000 TNT bursts each.
The replay matched block state, drops, RNG, hits and pushes. The timed runs omitted the diagnostic probes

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

Each 120-wave sprint used less server CPU and allocated fewer bytes per tick with the patch.
The 13 charges never reach the stack threshold. The copied box alone cannot explain this difference.
Both B maxima fell at the wave setup offset. Wave p99 rose in A/B and fell in B/A

Repeat server CPU fell by 31.25 ms in both pairs, two Windows timer steps. First-burst CPU rose by
62.5 and 187.5 ms. Repeat elapsed time fell by 707 ms in A/B and rose by 59 ms in B/A. The client
shared the machine. We kept the patch opt-in for the next test to isolate first-burst CPU from chunk work

### Cold bursts and stack bounds

We counted server thread cycles inside the first 10,000 TNT tick and its repeat in the same JVM.
These scopes exclude one another. The build includes section entry through the constructor return.
Chunk calls include work the server ran while waiting. The table uses the original stack loop without JFR

| Scope                    | First M cycles | Repeat M cycles | First ms | Repeat ms |
| ------------------------ | -------------: | --------------: | -------: | --------: |
| Stack bounds, once       |          33.97 |           33.41 |     8.20 |      7.98 |
| Target lookup less build |         742.11 |          414.94 |   179.96 |    100.91 |
| Damage less lookup       |       2,893.15 |        2,077.50 |   727.61 |    609.38 |
| Blocking chunk calls     |         441.39 |          241.27 | 7,014.79 |    114.30 |

Both ticks made 108,708 blocking chunk calls and entered 99 managed waits. The server ran 1,603 tasks
during cold waits and 213 on repeat. No blocking chunk call ran inside `hurtEntities`. Chunk work
accounted for 200 million of the 937 million extra cycles. The bounds added less than one million

In a separate recording, HotSpot deoptimized `TntStack.visitCharges` on a missed golem box at 264 ms.
C2 compiled it again at 486 ms. The first managed wait came at explosion 1,673 in both recordings.
We now check mixed entries through the last non-TNT entity, then continue on the same iterator.
A callback that moves TNT still forces individual box checks for the remaining entries

JFR showed no repeat of that deoptimization. Lookup through explosion 256 took 583 million cycles
before the split and 231 million after it. Over the whole first burst it took 1,064 and 708 million
respectively. These two instrumented runs isolate one spike. Other damage work still costs more cold

We then toggled the entire stack feature against the full scan without probes or JFR. Each fresh JVM
used the same 153-JAR pack, 7,200 warm-up ticks, 2,400 measured ticks and two 10,000 TNT bursts.
The controlled replay matched. Each measured run produced 120 waves of 13 TNT and 1,440 pushes.
CPU columns cover the server thread. Wave p99 covers all 2,400 ticks

| Run | Stacks | First s | CPU ms | Repeat s | CPU ms | Wave p99 ms |
| --- | ------ | ------: | -----: | -------: | -----: | ----------: |
| A1  | Off    |   10.44 |  1,406 |     1.03 |    922 |        1.99 |
| B1  | On     |    8.80 |  1,531 |     2.05 |  1,172 |        1.41 |
| B2  | On     |   40.43 |  1,656 |     7.57 |  2,047 |        9.38 |
| A2  | Off    |   13.95 |  1,391 |     1.05 |    984 |        1.69 |

Server CPU rose in both orders, even on repeat. The client shared the machine. B2 also had the
slowest wave setup tick (63.82 ms) before the first dense stack. Its first burst used 31.80 s of
process CPU against 24.02 s in A2. We cannot attribute that outlier to the stack loop.

### Single vs split stack loop

We kept `mixin.tnt.stacks` and `mixin.tnt.teams` on in both builds. A reconstructs the single
loop by testing the entry type throughout a full hit. B stops testing it after the last non-TNT entry.
Only `TntStack.class` differed. We pinned the same pack and tick counts to logical CPUs 8, 12 and 14.
The two-explosion replay matched, including the order of hits and pushes. The 10,000 TNT bursts
counted explosions without recording target order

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

The split loop saved 25 and 49 MB on repeat. Server CPU fell in A/B and rose in B/A on both bursts.
We kept the split loop. These runs predate velocity sharing in `mixin.tnt.stacks`

## Block rays and chunk reads

Minecraft asks the entity stored in `EntityBasedExplosionDamageCalculator` for block resistance and
destruction rules. Lithium also calls that entity. A dangerous wither skull can lower obsidian resistance
to 0.8 even when TNT caused the explosion. Both shortcuts require the calculator to use that exact TNT

A power 4 ray samples at most 24 points. A 15 by 15 by 15 box covers them. Takt marks obsidian and
bedrock in a 512-byte mask. Other blocks or missing chunks take the original path. Minecraft needs air
positions in order, so Takt precomputes 1,352 steps in 31.7 KiB and tracks first visits in another 512 bytes.
In air the mask took 138 to 141 µs. Checking the last cell first took 191 to 197 µs. Keep the mask

Lithium 0.26.6 uses the same predicate for both skip-air modes. Calling `lithium$setSkipAir` again restores
counting. Takt kept returning zero after that switch while Lithium counted 1,155 hits in the GameTest.
The adapter must follow both setters. When counting is off it only needs to reject unsupported blocks.
Only the standalone tracer reads the 512-byte shield mask

Lithium can skip traversal when it explicitly discards air positions and their count. Both paths draw one
strength per ray. With visibility enabled, we toggled `mixin.tnt.rays` and the adapter together.
After 20 and 1,000 warm-up TNT, we reset the glass, golems and seeds between bursts.
Each cell gives ms per tick with the patch off / on. The probe timed each Lithium chunk read, adding
more overhead to the build that did more reads

|    TNT | With Lithium and VMP | Without either mod |
| -----: | -------------------: | -----------------: |
|    100 |        35.89 / 23.81 |      86.77 / 51.22 |
|    500 |      167.97 / 127.99 |    522.98 / 248.85 |
|  1,000 |      380.70 / 211.48 |   1031.43 / 380.60 |
| 10,000 |  10,185.36 / 7724.77 |           Untested |
| Repeat |    3665.21 / 1175.63 |           Untested |

At 10,000 TNT, Lithium made 44,758 chunk reads instead of 2,152,795. It still handled 337 blasts including
the first glass hit. Knockback threw TNT over 170 blocks. The first burst spent 6.36 and 6.09 s in reads
over 1 ms. The repeat spent 1.25 and 0 ms there. Entities still took 749 ms with the patch on

A separate trace found 117 distinct chunks. All 99 slow reads were first requests for missing chunks that
the rays reached. In the reference, `waitForTasks` took 6.87 of 7.05 s in slow reads. Lithium already reuses
the last chunk. That can't remove these misses

Ordered positions, damage, pushes, velocities and the next RNG draw matched within pairs. Without Lithium
or VMP the 1,000 TNT test matched all 761,092 positions. GameTests cover shield gaps, a breakable wall,
fluid, a custom calculator and section crossings

### First ray into a cold chunk

Lithium checks bounds and remaining strength before visiting a new cell. It reuses block resistance and the
last chunk. On a miss, the server thread requests `FULL`. C2ME's off-thread shortcut doesn't apply here.
We traced the first `getChunk` per chunk and checked C2ME's status future before wrapping it, as in the
[chunk promotion trace](worldgen.md#cold-chunk-requests)

With the full pack and 10,000 TNT, 44,758 ray reads touched 117 chunks. The first request had a pending
future in 99 chunks. All 99 rays crossed a chunk boundary and sampled air. We only knew that after loading.
Those calls took 5.78 s of the 7.56 s burst and 21 ms on repeat. Both bursts had the same 99 pending futures

For ordinary TNT, even a solid block with zero resistance costs `(0 + 0.3) * 0.3` in strength.
We checked what skipping reads at or below that threshold could save when Lithium discards air hits

| First stronger read in the chunk | Chunks |
| -------------------------------- | -----: |
| First request                    |     58 |
| Later ray in the same explosion  |     20 |
| Later explosion                  |     19 |
| None observed                    |      2 |

Keep the loading call. The last two reads together cost 15.3 ms, about 0.2% of the burst. A hit in Lithium's
block cache can hide another ray, so even those two reads may still be necessary. Vanilla also records air
positions, and custom damage calculators can change resistance. Treating a missing chunk as air would skip
real blocks. For the longer waits, see [generation and structure loading](worldgen.md#work-behind-the-waits)

## Block drops

Explosion stacks fill at 16. The normal merge check can still accept the stack up to 64 and copy it to
transfer zero items. Reject that merge and keep searching. During merging, skip the full prefix with a
cursor owned by the explosion. Iterate from zero for spawning. Use the original iterator for up to one stack

With 12 TNT and 628 Netherrack blocks, the guard cut merge attempts from 3,062 to 585. Across three pairs,
median interaction allocation fell from 3.51 to 3.04 MB. The cursor cut calls into the guard from 3,062 to
590 over twelve alternating bursts. Ordered drop positions, counts and IDs matched. Timing varied

For 1,200 inputs of one type the cursor took 30.5 µs, a mask 33.1 µs, the guard alone 121.4 µs and grouping
167.8 µs. Groups won with eight types. At 27 inputs the guard beat the cursor, 0.65 vs 1.13 µs. A GameTest
checks that 27 Netherrack blocks yield 27 items in two stacks

### Empty and single-stack drops

The [drop probe](../benchmarks/README.md#explosion-drops) ran 120 waves of 13 TNT per JVM with the full pack
(153 mod JARs, including Lithium and Polymer), JDK 25, three logical CPUs and a 4 GiB heap. Each uncapped run
used 7,200 warm-up ticks and 2,400 measured ticks. Of 1,560 explosions, 1,200 had no blocks to process,
240 spawned one stack and 120 spawned three. The empty case says nothing about blocks that roll no loot

Toggling `mixin.tnt.drops` raised allocation from 88 to 96 B per empty interaction and from 112 to 136 B
when collecting the first stack. There is nothing to merge yet. We tried sharing an empty iterator and calling
the list directly for Takt's own short lists. A used the existing cursor and B added both shortcuts

| Run |   TPS | CPU µs/tick |  B/tick | p95 ms | p99 ms | Max ms |
| --- | ----: | ----------: | ------: | -----: | -----: | -----: |
| 1 A | 3,480 |       240.9 | 122,021 |  0.951 |  1.081 |  1.450 |
| 1 B | 3,173 |       260.4 | 122,515 |  1.048 |  1.220 |  1.770 |
| 2 B | 3,091 |       266.9 | 122,998 |  1.021 |  1.208 | 20.046 |
| 2 A | 3,431 |       227.9 | 118,286 |  1.016 |  1.135 |  2.106 |

CPU and allocations cover the server thread. B cut empty interactions to 64 B and single-stack collection
to 80 B. Collecting all 240 singles saved 13 µs and 4 µs per run. Spawning one item alone averaged 17 to 22 µs.
All 1,200 empty interactions combined took at most 113 µs

Keep the existing cursor. Both pairs lost throughput and allocated more overall. Ticks without explosions
also took 27 and 70 ms longer in total, so the drop timings cannot explain the gap. JFR showed an 18.43 ms
GC pause during the 20.05 ms tick. All runs matched on spawn order, block positions, item IDs and counts
(600 stacks, 2,520 items). The separate replay matched on damage, pushes, blocks, drops and the next random draw

## Repeated explosions and large bursts

We compared the combined visibility and damage patch (A) with the split patches (B), both enabled.
Each [TNT scenario](../benchmarks/README.md#tnt-explosions) ran 120 waves after warm-up, then two
10,000 TNT bursts with drops off. All runs had 1,440 pushes, 1,560 wave explosions and 120 drop checks

| Run | Wave TPS | p99 ms | Explosion median ms | First burst ms | Repeat ms |
| --- | -------: | -----: | ------------------: | -------------: | --------: |
| A1  |  2479.41 |   1.84 |                1.31 |        7971.74 |   1412.18 |
| B1  |  2372.08 |   2.16 |                1.37 |        7717.40 |   1303.19 |
| B2  |  2313.21 |   2.00 |                1.35 |        7521.55 |    875.16 |
| A2  |  2671.26 |   1.60 |                1.17 |        7883.20 |   1161.73 |

B lost throughput on small waves and won both large repeats. A separate diagnostic repeat spent
674 ms processing entities and 177 ms on block rays. All eight timed bursts hit the command limit in
the older pack. Their timings exclude discarded commands

## Incendium command limit

Minecraft stopped the command chain at 65,536 operations. The trace ended in Incendium's
`entity/other/init` while checking `unstable_powder`. Later functions in the chain could miss that tick

Both tested builds spawned 12,000 TNT. The first, second and fourth checks counted 5,242, 10,484 and
12,000 initialized charges. All 12,000 exploded in one tick. The command limit doesn't explain why the
live server had exactly 10,000 charges

The local Incendium fork excludes TNT from the general clock and initializes the blacksmith's charge
when thrown. This belongs in the fork. Takt leaves the command limit alone

## Small TNT waves

After 7,200 warm-up ticks we alternated four combinations in both orders over 9,600 ticks in one JVM.
Each combination ran 120 waves of 13 TNT. All 480 drop checks passed

| Median explosion tick | Plain list | Drop cursor |
| --------------------- | ---------: | ----------: |
| Vanilla visibility    |   1.284 ms |    1.204 ms |
| Takt visibility scan  |   1.287 ms |    1.235 ms |

Before the [floor check](#stacked-tnt-on-a-full-block), all 15,840 visibility scans fell back.
The 66 scans per wave took a median of 10.5 to 10.8 µs combined, including timers. The cursor skipped
two full stacks per wave. Neither toggle explained the earlier 60 to 180 µs increase

## Accumulation in a lazy chunk

In the Nether a portal ticket kept a 3 by 3 area ticking entities inside a 5 by 5 area ticking blocks.
A pearl ticket gave one active chunk inside 3 by 3. In the block-only ring, the minecart stopped moving
but its pressure plate stayed powered even after a reload. We reset it once. The plate and repeater
switched back on when entity ticking resumed. Automatic rearming remains unverified

We used a private 3 by 4 by 5 tunnel bore schematic in chunk (39, 0) with a forced neighbor. The test excluded
players and portal traffic. Each JVM used the full pack with patched Incendium, Lithium, VMP, C2ME and two probes.
All 154 JARs outside Takt matched by SHA-256. A omitted Takt. B used defaults plus visibility and TNT damage
shortcuts. We used Minecraft 26.3, Loader 0.20.1, JDK 25, three logical CPUs and a 2 to 8 GiB heap

The 7,200 warm-up ticks stacked 900 TNT. The measured 2,400 added another 300 in every run.
The sampled fuse stayed at 80. CPU and allocation cover the server thread

| Run |     TPS | p99 / max ms | CPU ms/tick | kB/tick |
| --- | ------: | -----------: | ----------: | ------: |
| A1  |  998.86 | 2.52 / 34.24 |       0.859 |   1,241 |
| B1  | 1229.69 |  1.65 / 6.28 |       0.736 |   1,008 |
| B2  | 1213.76 | 2.14 / 14.49 |       0.742 |     973 |
| A2  | 1176.09 |  1.64 / 6.15 |       0.794 |   1,224 |

Takt allocated about a fifth less per tick. Uncapped throughput rose 23.1% and 3.2%. Both p99 and max
rose in the reverse pair. The assembly still produced one TNT every eight ticks. These are whole-mod results

## Chunk activation

We enabled entity ticks for 120 ticks with drops on, a stationary iron golem and nine Netherrack blocks on
obsidian. All 1,200 charges exploded on tick 78 in all four runs. We seeded launches and blasts.
A omitted Takt. B included both opt-in patches

Times are ms. Rays include chunk reads up to the start of entity processing. Blocks include drops

| Run | Whole tick |    Rays | Entities | Blocks |
| --- | ---------: | ------: | -------: | -----: |
| A1  |  10,418.91 | 9592.35 |   681.95 |   7.10 |
| B1  |   8,547.53 | 8167.34 |   243.95 |  10.31 |
| B2  |  10,486.55 | 9938.75 |   330.81 |   8.61 |
| A2  |   9,478.66 | 8749.47 |   598.29 |   4.40 |

Visibility calls fell from 379,493 to 1,767. The total tick went in opposite directions. A local probe
compilation overlapped part of B2. Separate matching traces recorded 224,474 reads across 71 chunks each.
On 51 calls the probe's `getChunkNow` returned null before the lookup. It didn't record the required
status or ticket changes. Time in `getChunk` accounted for 10.91 of 11.19 s without Takt and 7.74 of
8.03 s with it. The [replay](worldgen.md#cold-chunk-requests) traced all 51 waits to separate chunk promotions

All four timed runs matched on block order, one stack of nine drops, 567 non-TNT damage calls and
46.491703 remaining golem HP. In the matching traces, charge 1,201 launched during activation and ended
near (626, 198, 54). All 379,493 targets and impulses matched. Only the drop's final velocity differed
because it started with random horizontal motion

Two other traces without Takt gave 373,630 pushes and 46.55183 HP. The first blast already differed on
47 pushes. Shortening the placement delay from 450 to 385 ms reproduced the timed workload. The cause
remains open. A smaller 60-blast test also left one charge outside the active chunk in both runs
