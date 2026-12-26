# Entity ticking

[Documentation index](../README.md)

## Block contacts in the full pack

We toggled only `mixin.blockcontacts` with the [full pack](../benchmarks/mod-versions.md#full-pack) and five
Carpet players. Each fresh JVM ran 7,200 warm-up ticks and 2,400 measured ticks uncapped. Both walkers reached
27 waypoints, the fighter killed 57 husks, and the farmer and builder each completed 240 actions in every run

CPU and server columns give ms/tick. MB is process allocation per tick

| Run | Patch |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | ----- | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   | Off   | 406.20 | 2.19 / 3.11 / 4.29 / 12.38 | 3.44 |   2.38 | 2.188 |    57 |
| 2   | On    | 422.75 | 2.11 / 2.81 / 4.03 / 14.70 | 3.44 |   2.32 | 2.192 |    57 |
| 3   | On    | 412.16 | 2.16 / 3.02 / 4.13 / 25.21 | 3.61 |   2.37 | 2.165 |    57 |
| 4   | Off   | 420.17 |  2.14 / 2.83 / 4.06 / 9.30 | 3.24 |   2.32 | 2.187 |    57 |

The first pair gained 4.1% TPS with the patch. The second lost 1.9%. The longest ticks without GC were
7.60, 5.19, 6.07 and 5.40 ms. None of the samples from the 25 slowest non-GC ticks per run included
the block-contact traversal. The full trace contained only 7, 3, 3 and 2 such samples

In each run the slow ticks clustered on one phase of a 40-tick cycle. That accounted for 94 of the 100
slowest non-GC ticks. The workload checks for a husk on that interval. Samples also showed natural spawning,
chunk access and Lithium collision checks. The evidence supports keeping the current patch. For a closer
look at contact costs, use the water channels where every drop moves each tick

We shifted the husk timer in two diagnostic runs with the patch enabled. The original 40-tick peak dispersed,
but kills fell from 56 to 2 and from 60 to 15. The second test supplied a fresh sword for each window and
confirmed the target was still in reach at the end. The change in combat activity prevents attributing the
peak to the timer alone

## Husk timer and combat

We logged health before and after each hit, damage passed to the target, armor and sword wear. After 800 warm-up
ticks the fighter killed 12 husks in 480 ticks on the original schedule and 4 in 480 ticks after the shift

The summon set health to 1. In the shifted window two husks still had 1 health when hit. Two others had 30 health
and 7 armor. Each took 17 successful attacks. The first hit dealt 5.04 of 6 damage. At the 10-tick attack interval
the sword usually dealt 3.72 of 4.59. Both targets went from 2.62 to 18.62 health between attacks. The next four
hits spent durability without reducing health. A living target blocked the next summon. We also saw attacks on
dying targets return false

For the control we fixed the target UUID in the local datapack. The low two bits were zero, which skips the
Overworld buff under the pack's Buff Mobs rules. We kept the 40-tick period and the same five Carpet players.
After 1,200 warm-up ticks we ran two uncapped windows of 1,200 ticks in one JVM. The first pair yielded 29 and
30 kills. We repeated it with 40 ticks without new summons before each window to clear the previous target

Both windows then had 30 kills, 30 points of sword wear, 120 harvests and 120 placements. Each walker reached
13 and 14 waypoints respectively. The timer moved from phase 9 to 28 of world game time modulo 40. The slowest
median phase moved from 12 to 32. We excluded ticks overlapping JFR GC pauses

| Timer phase | Slow phase | Median at timer (ms) | Median at peak (ms) | Peak phase in top 25 |
| ----------: | ---------: | -------------------: | ------------------: | -------------------: |
|           9 |         12 |                 3.28 |                5.43 |                   11 |
|          28 |         32 |                 2.61 |                4.37 |                   20 |

The scheduled function itself took a median of 0.34 and 0.30 ms. The recurring peak came 3 and 4 ticks later,
at the next attack interval. The first pair showed the same pattern with delays of 4 and 6 ticks. JFR sampled
`Player.attack` in the first pair and natural spawning and inventory criteria on the slow phase in the second.
The samples cover several paths. The 61.72 ms maximum in the first matched window fell one tick after the timer

## Inventory checks after a hit

`Player.attack` handles damage, knockback, sweep attacks, item effects, stats and exhaustion. The weapon loses
durability in `itemAttackInteraction`. Later, the menu broadcasts the changed stack. The player's slot listener
calls `InventoryChangeTrigger`, which counts slots and checks active criteria. FriendStats also runs at trigger entry

The fighter had 43 slots and 4,368 active inventory criteria. Of these, 4,334 had a single item predicate. None
matched the damaged sword. Another 32 tested multiple items and two had no item predicate. One criterion constrained
slot counts. A durability change can satisfy a component predicate, so the trigger still needs to run

The first version of `mixin.inventory` counted direct single-item listeners as Minecraft registered and removed
them. If the changed item had a listener, the full traversal ran. Otherwise the trigger checked the remaining
criteria, including tags, item lists and slot conditions. The filter left the trigger entry and slot count intact

We ran the full pack uncapped with the patch on first and then off, in separate JVMs. Each window had 1,200 warm-up
ticks, 40 ticks to clear the last target and 1,200 measured ticks. Both runs had 30 kills, 13 waypoints per walker,
120 harvests and 120 placements. The table covers the 30 sword durability changes per run

| Filter | Median trigger (ms) | Median hit tick (ms) | Other fighter changes |
| ------ | ------------------: | -------------------: | --------------------: |
| Off    |               0.644 |                 6.01 |                     9 |
| On     |               0.188 |                 6.27 |                    10 |

The fighter picked up a carrot with the filter on and unlocked nine additional recipes. Before that pickup,
the first 14 hits with 4,368 active criteria took 0.194 ms per trigger at the median. The GameTests covered
listener replacement, removal, clearing, and awarding Stone Age again after revocation

### Award order and fixed loot

The original filter used a second hash map for general criteria. Its traversal order could differ from Minecraft's.
The new filter collects candidates in the order of the active map. The GameTest compares the sequence after
resizing the map, removing a listener and replacing a criterion

In the first order check we fixed the husk loot table to one rotten flesh per kill. The fighter collected 9 drops
with the filter and 13 without it. The eight simultaneous test awards matched in order, but the pickup timing
changed the sequence of other grants. The trigger median rose from 0.640 to 0.786 ms with the ordered filter

Cauldron Concrete Powder grants `cauldron_concrete_powder:inventory_changed` on each inventory change. Its reward
function immediately revokes the advancement, registering the listener again. This forced a rebuild on every hit.
The filter now uses the full map on the first check after a change. It builds the ordered subset only if the
listeners stay the same until the next check

We repeated B/A with the same warm-up and measurement windows. The local datapack suppressed random husk drops
and gave the fighter one rotten flesh per spawn. Both runs had 30 kills and 30 loot additions in the measured
window. All 124 fighter inventory changes matched across the run, including stack counts and sword wear

The probe recorded successful inventory awards in order for each player. All 180 fighter grants and 68 builder
grants matched, including repeated grants after revocation. The eight simultaneous test criteria fired in the
same order in both runs

| Filter | Median trigger (ms) | Median hit tick (ms) |
| ------ | ------------------: | -------------------: |
| On     |               0.568 |                 4.99 |
| Off    |               0.579 |                 5.06 |

With the original Cauldron Concrete Powder advancement, each revocation forced the next check to use the full map

### Inventory filter with the Cauldron fix

We ran the full pack in A/B and B/A order with a fresh JVM for each run. All four used the same Cauldron Concrete
Powder datapack override. It checks the player drop statistic once a second and disables the inventory advancement.
Only `mixin.inventory` changed between runs

Each run used 1,200 warm-up ticks, 40 ticks to clear the last target and 1,200 uncapped measurement ticks. Each
walker reached 13 waypoints. The farmer harvested 120 crops and the builder placed 120 blocks. The fighter killed
30 husks and received one rotten flesh per spawn. The 60 measured inventory changes matched in order, stack size,
durability and listener counts. Before the measured window the fighter landed 31, 29, 31 and 31 hits respectively

The probe recorded 56 fighter and 67 builder grants across each run, including eight simultaneous test criteria.
The order matched for each player. Cauldron Concrete Powder issued zero grants. The trigger timings cover the
30 durability changes in each window. Tick timings include the rest of the server work

|  Run | Filter | Trigger median (ms) | Hit median (ms) | Hit p95 (ms) | Hit max (ms) |
| ---: | ------ | ------------------: | --------------: | -----------: | -----------: |
|    1 | Off    |               0.540 |            5.53 |         8.01 |        20.61 |
|    2 | On     |               0.146 |            5.63 |        22.48 |        39.70 |
|    3 | On     |               0.148 |            6.08 |        13.36 |        15.49 |
|    4 | Off    |               0.570 |            5.80 |         9.42 |         9.80 |

|  Run |  TPS | Tick p95 (ms) | Tick p99 (ms) | Max (ms) | Other ticks over 10 ms |
| ---: | ---: | ------------: | ------------: | -------: | ---------------------: |
|    1 |  324 |          5.01 |          7.74 |    20.61 |                      7 |
|    2 |  230 |         10.35 |         25.33 |    46.55 |                     55 |
|    3 |  260 |          8.74 |         18.07 |    29.03 |                     37 |
|    4 |  260 |          6.46 |         16.57 |   112.32 |                     19 |

Other ticks exclude the fighter's recorded inventory changes. In run 2 the 39.70 ms hit spent 0.55 ms in the
trigger. The longest tick in run 4 fell outside those changes. The filter cut median trigger cost by about 73%
in both pairs. Median hit time and hit p95 rose in both pairs. The number of other ticks over 10 ms also rose.
Keep `mixin.inventory` opt-in until a comparison shows a repeatable gain for the full tick

## TNT explosion visibility

We fired 100, 500 and 1,000 TNT in one tick each in a local Nether copy with the
[full pack](../benchmarks/mod-versions.md#full-pack), Takt and two probes. Each burst used 49 positions
in one section, an obsidian floor and three iron golems. A 20 TNT burst warmed up the explosion path

The first probe counted rays with stone obstacles. Lithium resets its block shape cache per visibility
check. The last column sums distinct block positions within each explosion. Collision context can depend
on the target, so the position count alone cannot justify sharing shapes across entities

|   TNT |  Checks |      Rays | Shape misses | Positions |
| ----: | ------: | --------: | -----------: | --------: |
|   100 |   4,178 |   128,247 |       60,999 |     6,043 |
|   500 |  65,547 | 1,810,304 |    1,386,762 |    17,487 |
| 1,000 | 233,131 | 6,363,207 |    5,697,188 |    30,415 |

The first version of `mixin.explosionvisibility` skipped rays inside one loaded, empty section.
The [follow-up](#live-geometry-and-chunk-waits) covers TNT across section boundaries

For A/B we used glass obstacles, fixed entity IDs, zero initial motion and a fixed seed per explosion.
We disabled block drops and cleared the previous golems before removing their drops. Earlier runs left
iron and poppies in the arena, changing the target list. Each arm ran in a fresh JVM

|   TNT | Checks off | Checks on | Visibility ms off / on | Tick ms off / on |
| ----: | ---------: | --------: | ---------------------: | ---------------: |
|   100 |      4,172 |       282 |           31.51 / 6.24 |   164.86 / 76.60 |
|   500 |     65,542 |       977 |         306.38 / 20.34 | 886.90 / 1267.16 |
| 1,000 |    233,126 |     1,808 |         645.00 / 21.76 | 1306.44 / 627.94 |

The 302,840 ordered hit records matched byte for byte. Each record included the explosion number,
target ID, damage, damage result, push vector and resulting velocity. Golem health and motion matched

At 500 TNT, entity processing fell from 421 to 300 ms while the rest of the tick grew from 466 to 967 ms.
Keep the feature opt-in. The single ticks include probe overhead and the total time varied across runs

### Block rays and repeated distance checks

We timed the call to `calculateExplodedPositions` from outside the method. Lithium replaces the vanilla
loop, so counting vanilla block reads alone missed its work. With visibility enabled, 500 TNT sent
676,000 block rays and reached 3,683,816 air checks. The two warm ticks took 188 and 184 ms, including
86 and 88 ms to find the affected blocks. Applying the block changes took less than 1 ms in each tick

Reusing the normalized distance for damage gave identical hit records at 1,000 TNT. The two middle runs
with reuse took 123 and 78 ms in `hurtEntities`, followed by 74 ms without reuse. We kept the original
calculator

### Live geometry and chunk waits

The 10,000 TNT burst returned 9,244,599 candidates. The distance test rejected 1,860,712.
Moving that test into the lookup would check later targets before earlier hits could move them.
Only 376 of the 7,383,887 pushes repeated the preceding direction input. We kept the original loop

Reusing the distance for TNT normalization gave identical ordered hit records. Entity times went
from 971 to 1,001 ms in A/B and from 847 to 941 ms in B/A. We dropped the change

Instead, we check the live sections between the blast and each TNT box, including both ray endpoints.
For nonempty sections we check just the intersecting cells. A missing chunk or any non-air cell sends
the target through the original raycast. A damage callback can place a block between targets, so
we never carry the block ray mask across hits

In the repeated burst this cut calls to `getSeenPercent` from 100,606 to 2,289. The 384,017,060 bytes
of ordered damage, target, push and velocity records matched. Both runs also hashed affected blocks
in order and the next random draw. We enabled `mixin.explosiondamage` and `mixin.explosionvisibility`
for this comparison. Both default to off

Lithium requested 117 distinct chunks in 44,758 calls. Each of the 99 slow reads in the first burst
was the first request for a missing chunk. We checked the recorded center and ray direction against
the requested coordinates. All 99 rays reached their chunks. Explosion 1,673 waited longest for
chunk (41, -4). In the reference run the server spent 6.87 s in `waitForTasks` during 7.05 s of slow
reads. Samples showed C2ME wrapping Minecraft's blocking wait. The repeated burst spent 5.37 ms
waiting. Reusing the last chunk would miss the cold reads and Lithium already does that

### Piston waves and 10,000 TNT

We ran the [TNT scenario](../benchmarks/README.md#tnt-in-the-nether) with the
[152-JAR fixture](../benchmarks/mod-versions.md#full-pack) on Minecraft 26.3, Loader 0.20.1 and JDK 25.
A used the build before the refactor with its combined visibility and damage patch enabled. B used the
refactor with both patches enabled. Both ran with Lithium, VMP and C2ME. Farm rules were off

Each fresh JVM ran 7,200 warm-up ticks followed by 2,400 measured ticks uncapped. Each measured interval
had 120 waves, 1,440 piston pushes, 1,560 explosions and 120 successful drop checks. CPU columns give
ms per tick. The last column gives server thread allocation in decimal kB per tick

| Run |     TPS | p95 / p99 / max (ms) | Process CPU | Server CPU |     kB |
| --- | ------: | -------------------: | ----------: | ---------: | -----: |
| A1  | 2479.41 |   1.39 / 1.84 / 5.85 |       0.840 |      0.326 | 164.92 |
| B1  | 2372.08 |   1.39 / 2.16 / 4.66 |       0.866 |      0.352 | 166.41 |
| B2  | 2313.21 |  1.43 / 2.00 / 31.47 |       0.957 |      0.306 | 165.04 |
| A2  | 2671.26 |   1.27 / 1.60 / 3.10 |       0.755 |      0.267 | 166.28 |

B lost throughput and raised p99 in both pairs. Median explosion ticks rose from 1.31 to 1.37 ms in A/B
and from 1.17 to 1.35 ms comparing A to B in the reverse pair. The 31.47 ms peak fell on the drop check.
B2 recorded one 31 ms collection. B1 had none. The slowdown on explosion ticks needs a separate check

After the waves, each JVM ran two single ticks with 10,000 TNT and block drops off. The last two columns
measure the server thread during the repeat. Both runs include time spent in the modpack's scheduled functions

| Run | First (ms) | Repeat (ms) | CPU (ms) | Allocated (MB) |
| --- | ---------: | ----------: | -------: | -------------: |
| A1  |    7971.74 |     1412.18 |  1296.88 |        1002.02 |
| B1  |    7717.40 |     1303.19 |  1203.13 |         835.07 |
| B2  |    7521.55 |      875.16 |   859.38 |         819.19 |
| A2  |    7883.20 |     1161.73 |  1078.13 |        1126.50 |

B finished the repeat faster in both orders. Only B2 met the one-second target. All eight bursts hit
the 65,536 command limit. A separate trace caught Incendium's `entity/other/init` checking for
`unstable_powder` when execution stopped. All 10,000 TNT still exploded in each tick. These timings
exclude the work Minecraft dropped from the command queue

In the diagnostic repeat, entity processing took 674 ms and block rays took 177 ms. The two most frequent
server thread samples were the live empty-section check and Minecraft's entity lookup. Sampling ran in a
separate JVM from the four timed runs

### Lazy chunk detector

We placed the 3 by 4 by 5 tunnel bore in one block-ticking Nether chunk. The snapshot had a minecart on the
incline, a powered oak pressure plate and an extended piston. The plate stayed powered after the chunk lost
entity ticks, even on a separate unload and reload. With a minecart crossing a portal, we observed 3 by 3
entity-ticking chunks inside a 5 by 5 block-ticking square. A separate pearl ticket gave 1 inside 3 by 3

To start the paired test we replaced the pressure plate once while the cart was idle. We left both torches,
the cart and the repeater in place. At 40, 200, 240 and 480 ticks we counted 5, 25, 30 and 60 primed TNT.
The sampled fuse stayed at 80. The plate and repeater switched on when entity ticking resumed

With fixed launch seeds both runs reached 61 charges. Sixty exploded together. One flew into another chunk
at X 618. The remaining position, nine block hits, next random draws, 51 damage calls and 1,824 pushes matched.
The golem had 46.814137 health left. Visibility calls fell from 1,824 to 111. The release tick differed by one
server tick during chunk activation. This test covers the release after a manual reset. It does not show
automatic rearming

### TNT in air and around obsidian

We repeated the glass and golem test with the existing visibility patch on in both arms. We toggled
`mixin.explosionrays` and its Lithium adapter together. Each arm started a fresh JVM, fired 20 and then
1,000 TNT to warm up and recorded one full tick per burst. We reset the glass, golems and seeds between bursts

|    TNT | Lithium + VMP off/on (ms) | Neither mod off/on (ms) |
| -----: | ------------------------: | ----------------------: |
|    100 |             35.89 / 23.81 |           86.77 / 51.22 |
|    500 |           167.97 / 127.99 |         522.98 / 248.85 |
|  1,000 |           380.70 / 211.48 |       1,031.43 / 380.60 |
| 10,000 |      10,185.36 / 7,724.77 |                Untested |
| Repeat |       3,665.21 / 1,175.63 |                Untested |

These are local diagnostics. The probe timed Lithium chunk reads individually, adding more overhead to the arm
that did more reads. Compare within each column. The smaller pack also ran without Lithium's own explosion changes

At 10,000 TNT, knockback sent some charges over 170 blocks from the arena. On the first pass, 99 calls to
`getChunk` over 1 ms took 6.36 s off and 6.09 s on. On the repeat those calls took 1.25 ms off and zero on.
The patch cut Lithium's chunk reads from 2,152,795 to 44,758. It left 337 explosions to Lithium, including
the first one that hit glass. The second pass spent 749 ms in entity processing with the patch on

For regular power 4 TNT, the longest ray samples 24 points. A 15 by 15 by 15 box covers all of them. Takt reads
loaded sections and marks obsidian and bedrock in 512 bytes. Other blocks or missing chunks take the original path.
Vanilla still needs the air positions. We precompute 1,352 steps in 31.7 KiB and use another 512 bytes to track
first visits. Lithium can skip the walk when it discards both air positions and their count. Each path still
draws one strength per ray

Within each pair the ordered checksums matched for positions, damage, pushes, velocities and the next random draw.
The golem records matched byte for byte. At 10,000 TNT both arms made 7,383,887 pushes. Without either mod the
1,000 TNT bursts returned the same 761,092 positions. GameTests cover a gap between shield blocks, a breakable
wall, fluid, a custom calculator and section crossings. We also ran with each mod alone and both patches disabled

On the vanilla path, checking the last visited cell cost 191 to 197 µs in air against 138 to 141 µs for
the bit mask alone. With a floor it took 110 against 75 µs. We kept the mask and check the shield first.
The Lithium adapter only takes the shortcut after Lithium explicitly allows discarding the air count

### Explosion drops

We fired 12 TNT into Netherrack in the full pack with block drops on. Each burst used the same seeds.
Of the first four bursts, two hit only 24 and 9 blocks. We used the last six bursts, three per variant,
with 628 blocks each. The ordered hashes of item IDs, counts and drop positions matched for every explosion

Minecraft caps combined explosion drops at 16. A full Netherrack stack can still pass the normal
64-item merge check. The merge then copies the stack and transfers zero items. `mixin.explosiondrops`
skips the merge at 16 and lets the collector continue to the next stack

| Per burst                                   |         Off |          On |
| :------------------------------------------ | ----------: | ----------: |
| Merge attempts reaching the original method |       3,062 |         585 |
| Median block interaction allocations        | 3,511,864 B | 3,036,280 B |
| Median block interaction time               |    10.39 ms |     8.19 ms |

One patched burst took 19.42 ms. The allocation reduction held across all three pairs. A GameTest
checks that 27 Netherrack blocks still yield 27 items in two stacks. Of 240 explosions in a separate
80 TNT test, 123 had no affected blocks. Their empty interaction calls took 49 µs in total

We also tested a cursor, a bit mask and item groups against the full-stack guard. With 1,200 single-item
inputs of one type the cursor took 30.5 µs, the mask 33.1 µs, groups 167.8 µs and the guard 121.4 µs.
Groups won with eight item types. At 27 inputs of one type the guard took 0.65 µs against 1.13 µs for the
cursor. We keep the original iterator for lists with at most one stack

The cursor belongs to one explosion. It skips a prefix of full stacks only during merging. The final spawn
pass still starts at zero. In twelve alternating bursts of 12 TNT, the same 628 drops reached the collector.
Calls to the merge hook fell from 3,062 to 590. Both paths did 585 actual merges or attempts after the guard.
The ordered item, position and count hashes matched. Block interaction time varied too much to claim a speedup

### Primed TNT damage

With the visibility patch enabled, 10,000 TNT on the same 49 positions produced 7,383,887 pushes and
100,606 visibility checks. The first run made 7,383,887 damage calls. Primed TNT returned false on
every call, so we tested skipping its damage calculation while keeping knockback and the normal
damage path for other targets

The probe compared a running hash of target IDs, push vectors and resulting velocities in hit order.
It also compared the golem damage and motion records byte for byte. The first pair took 7.63 and
3.85 seconds. Block ray time alone fell from 5.30 to 2.34 seconds. The first reverse run accidentally
used the shortcut in both ticks, so we excluded it from the comparison

After a 10,000 TNT warm-up we ran four bursts in A/B and B/A order in one JVM. The probe checked the
damage count on every run. Only the 2,289 golem damage calls remained in B. All four push hashes and
the golem records matched. Timings include the probe

|  Run | Skip TNT damage | Tick (s) | Server CPU (s) | Entities (s) | Block rays (s) |
| ---: | :-------------- | -------: | -------------: | -----------: | -------------: |
|    1 | No              |    16.54 |           4.75 |         8.25 |           5.16 |
|    2 | Yes             |     5.39 |           3.70 |         1.73 |           3.14 |
|    3 | Yes             |     5.38 |           3.67 |         1.66 |           3.29 |
|    4 | No              |    10.92 |           4.08 |         3.68 |           6.37 |

Server CPU covers the interval from the first explosion to the end of the level tick. Wall time varied
even in the block path. The CPU reduction was 22% and 10% in the two pairs. The patch targets primed TNT
with the standard entity-based calculator. Keep it opt-in because other mods can inject damage callbacks

### Piston movement during a sprint

In a 30-second Spark profile of the server thread, `PistonMovingBlockEntity.moveCollidedEntities` took
54.3% of samples. `Entity.move` accounted for 31.4% and `applyEffectsFromBlocks` for 15.7% through
the piston caller. These include collision resolution and block contact checks. The piston invokes
the latter even when the movement limit leaves the entity in place

With 600 primed TNT against an obsidian stop, 300 of 1,200 pushes left the target in place. All 300
still touched the moving piston. With fire beside the stack, some stationary checks also reached a
second block. We kept the stationary path

The moving sweep accounted for 10.7% of the profile. We extended the direct endpoint walk to boxes
under one block tall on single-axis moves. The swept corner must stay inside its starting cell. A
comparison against Vanilla covered 223,223 eligible sweeps, including visit order, steps and cancellation

We ran two A/B pairs with 3,000 TNT in the full pack after four 600 TNT warm-ups. Each push used two
ticks with fire beside the stack. Each pair covered free movement and an obsidian stop. The direct walk
handled 4,500 of 6,000 pushes in both cases. The position, velocity and fire tick hashes matched

| Setup | Pair | Contact ms A / B | Allocated MB A / B |
| :---- | ---: | ---------------: | -----------------: |
| Free  |    1 |    24.17 / 12.84 |        8.08 / 4.84 |
| Stop  |    1 |     15.60 / 9.85 |        5.89 / 2.68 |
| Free  |    2 |      9.31 / 5.50 |        6.01 / 3.78 |
| Stop  |    2 |      7.78 / 3.13 |        4.84 / 2.50 |

These are sums for `applyEffectsFromBlocks` across the two piston ticks. The JVM was still warming up,
so the timings describe the tested path only

### Piston sweep geometry

Lithium 0.26.6 reuses shapes for the moving block. Minecraft 26.3 still offsets each part of the shape and computes
its swept box inside the entity loop in `moveCollidedEntities`. The two parts of a piston head can both matter.
Minecraft stops checking parts once one of them pushes the target the full distance

We pushed 3,000 primed TNT east over obsidian in the Nether. Across two piston ticks we counted 10,500 part sweeps
on the open path and 9,000 against a stop. Each tick used just two distinct swept boxes. These counts exclude the
outer box used to find entities

The prototype prepared both boxes once per tick and checked each target in order. It rebuilt the boxes if a
callback changed the piston. For Lithium cuboids we used the shape bounds directly. Without Lithium we took the
parts from Minecraft. Both paths left single targets and shapes with more than two parts on the original loop

With and without Lithium the prototype made four part sweeps per full push. The ordered hashes covered target IDs,
positions, velocity, fire ticks, fall distance and collision flags. They matched for the open path, the stop, sticky
pistons pushing slime or honey, one TNT and twelve TNT. We checked the no-Lithium path for behavior and call counts only

We timed the complete collision method separately in the full pack with Lithium. Each fresh JVM ran ten rounds.
The table gives median milliseconds per push over the last five. We then alternated the original and patched methods
in one JVM, repeating A/B/B/A three times and taking the median of the last two groups. That last prototype used
a shared empty iterator in the bypassed part loop

| Setup | Fresh A | Fresh B | Same JVM A | Same JVM B |
| :---- | ------: | ------: | ---------: | ---------: |
| Free  |    6.50 |    8.05 |       7.82 |       9.22 |
| Stop  |    6.55 |    7.69 |       8.39 |       7.40 |
| Slime |    0.83 |    0.68 |       0.83 |       1.05 |
| Honey |    1.02 |    1.16 |       1.13 |       1.55 |

Slime and honey used 600 TNT each. Slime launched the targets on the first tick. We timed only calls that moved
targets. The shared iterator saved 192,000 bytes across 6,000 pushes compared with the first same-JVM prototype.
Late in the run the original free push allocated 9,809,584 bytes and the prototype allocated 9,810,672

#### Why the short runs differed

We traced HotSpot compilation and timed the free push in the full pack with Lithium. The server alternated A/B/B/A
for 56 pushes in one JVM. The original loop reached C2 after about 20 pushes across both variants. The prototype
reached it after about 38. Counting fewer loop iterations can delay compilation. The original runs had no JIT log,
so we can't assign their entire difference to warm-up

C2 inlined the box offset, movement area and intersection checks. Its compilation log shows it eliminated both
temporary AABBs and the part iterator in the original loop. It also inlined the prototype's piston state check.
The piston head used an `ArrayVoxelShape` with a plate and a rod. Lithium's single-cuboid shortcut never applied

We replayed both ticks on the same target lists without moving entities. Each variant calculated and hashed the
pushes 32 times per batch. These are medians over the last 12 of 24 batches, in microseconds per 3,000 targets

| Geometry          | Tick 1 | Tick 2 | Bytes per tick |
| :---------------- | -----: | -----: | -------------: |
| Original          |  29.84 |  45.52 |            352 |
| Prepared boxes    |  29.37 |  44.56 |            352 |
| Skip state check  |  29.97 |  44.17 |            352 |
| East only, scalar |  16.69 |  20.15 |            304 |

All four produced the same ordered push hashes. The scalar loop assumed an extending east-facing head with two
parts. Even that shortcut saved only about 0.04 ms per full push. Removing the state check bought little and
would miss a piston finishing during an entity callback

Over the last 16 real pushes the median total was 6.54 ms for A and 6.32 ms for B. In the last eight it was
6.21 and 6.32 ms. Moving the entities took 5.86 and 5.71 ms over the last 16, roughly 90% of the total.
Instrumentation adds overhead, including two timer reads per move. The first cold push had a different state
hash, also seen on the first push of earlier A and B runs. All 55 subsequent pushes matched. The
[section test](#tnt-only-sections) below traced the two free push hashes to signed zero. Keep Minecraft's loop

### Inside a piston push

We timed nested calls in `moveEntityByPiston` over 24 free pushes with 3,000 TNT. The last eight gave medians
of 5.63 ms in `Entity.move` and 3.21 ms in `applyEffectsFromBlocks`. Timing each call adds overhead. Even an
empty pair of reads cost 0.12 ms across 6,000 moves. These times don't add up to the earlier 5.86 ms sample

Collision resolution took 2.31 ms inside movement. Lithium already narrows the search box for single-axis moves
and defers entity and border checks. Inside block effects, `checkInsideBlocks` took 1.85 ms, including 1.50 ms
walking the blocks. Lithium's collision search runs separately from this walk

When the box starts inside one cell and travels less than a block on one axis, only the neighboring cell can
be new. Visit it at step 1. Keep the general sweep for uncertain edges and boxes large enough for Minecraft's
clip adjustment to change the cells. This works with and without Lithium

We used one fresh JVM per build with the full pack and Lithium. Each ran 16 free pushes and 16 against obsidian,
alternating with fire next to the TNT. Medians cover the last eight per case. Times are ms per two-tick push

| Setup | General sweeps A/B | Block effects A/B | Full method A/B |
| :---- | -----------------: | ----------------: | --------------: |
| Free  |        1,500 / 500 |       2.77 / 2.59 |     9.15 / 8.18 |
| Stop  |              0 / 0 |       2.41 / 2.18 |     8.78 / 7.97 |

Both runs had the same push counts and ordered state hashes in all 32 pairs. The stop control got faster too.
The short A/B can't establish a total time saving. An isolated replay of the centered TNT crossing allocated
352 bytes per visit on the general path and zero on the direct path with a checksum visitor. The direct path
avoids building a visited set for 1,000 crossings per free push. A separate comparison against unmodified
Minecraft matched block order, step numbers and cancellation for 120,704 eligible axis moves

### Collision lists for primed TNT

We pushed 3,000 TNT over obsidian in the full pack, first with a clear path and then against a wall. Each push
ran for two ticks. We used one fresh JVM per build, alternating the two setups for 20 rounds. The tables show
medians over the last eight rounds for `Entity.collide` in ms and decimal MB per push. We counted list sizes
in a separate round after timing

With Lithium, all 6,000 free moves left the block, entity and trailing collision lists empty. At the wall,
the sweeper held the last block back and Lithium added it to the trailing list on all 6,000 moves

On one horizontal axis, Takt passes Lithium's sweeper directly to `Shapes.collide`. We reuse the pending
entity list for entities, the world border and the final block in that order. This skips the lazy list, its
backing list and the separate trailing list. Only ordinary primed TNT with no step-up uses this path.
Turn off either `mixin.pistonmovement` or `integration.lithium` to leave it to Lithium

| With Lithium | Original ms | Direct ms | Original MB | Direct MB |
| :----------- | ----------: | --------: | ----------: | --------: |
| Free         |        2.90 |      2.30 |       4.956 |     3.744 |
| Wall         |        2.89 |      2.87 |       5.592 |     4.944 |

Without Lithium, Minecraft collected zero shapes on the free path and one at the wall. We tried Guava's
iterator overload inside the collector and at its caller. Both skipped the builder but allocated more overall

| Without Lithium | Free ms | Wall ms | Free MB | Wall MB |
| :-------------- | ------: | ------: | ------: | ------: |
| Original        |  233.06 |  257.10 |   3.924 |   5.988 |
| Collector       |  182.00 |  209.48 |   4.212 |   6.132 |
| Caller          |  181.65 |  200.27 |   4.596 |   6.516 |

The caller probe also timed `getEntityCollisions` before the block list was built. That lookup took 172.35 ms
free and 188.17 ms at the wall. It dominates the comparison, so we can't credit the block list changes for the
timing difference. Keep the original vanilla path

Position, velocity, collision, fire and fall hashes agreed after the first free push in all five JVMs.
The first free push produced the same two startup hashes seen in the earlier geometry test, including on the
unmodified control. GameTests cover a boat before a wall and a push
across two blocks with different collision faces

### TNT-only sections

Without Lithium, Minecraft checked 3,000 bounding boxes for each of 6,000 moves. It excluded the moving
entity itself and called `canCollideWith` 17,994,000 times. All candidates were ordinary primed TNT.
`PrimedTnt` inherits `Entity.canBeCollidedWith`, which returns false

`mixin.pistonmovement` counts exact `PrimedTnt` instances on successful section adds and removals. For a TNT
collision query, Takt marks the search box when Minecraft inflates it. If the count matches the section size,
we skip its iterator. This cut both counts to zero. Each section in the search gets its own check

We first ran A/B without Lithium. The prototype copied the inflated box and still created the iterator.
That cost an extra 1.2 MB per push. The final version marks the box during inflation and skips the iterator
allocation. We ran B/A in fresh JVMs with the same local pack and recorded velocity before and after each move

We alternated free pushes and wall stops for 12 rounds per build and counted candidates in a separate round.
The table gives medians over the last eight rounds in ms per two-tick push. Total covers `moveCollidedEntities`,
including probe overhead. The lookup column covers only `getEntityCollisions`

| Setup | Lookup A | Lookup B | Total A | Total B |
| :---- | -------: | -------: | ------: | ------: |
| Free  |   213.21 |     0.31 |  232.26 |   14.27 |
| Wall  |   227.21 |     0.34 |  248.98 |   16.36 |

Total allocations fell from 12.33 to 11.32 MB on the free push and from 13.87 to 12.71 MB at the wall.
The first round started with vertical speed `+0.0` in B and `-0.0` in A. Accounting for signed zero in the
velocity hash reproduced all four first-round hashes exactly. The other 24 push pairs matched bit for bit
in the recorded hashes

GameTests check that ordinary queries still see the TNT, a boat can replace TNT after a section crossing,
and a solid TNT subclass still blocks movement

### Mixed TNT sections

We repeated the two-tick test without Lithium and spawned one dropped stone halfway through the 3,000 TNT.
The item sat beside the piston in the same section. With the TNT-only shortcut, that one item brought back
all 17,994,000 TNT pair checks and added 6,000 item bounding box checks

The first mixed-section patch counted ordinary TNT. Where it held a majority, the first TNT collision
query collected the remaining entities in section order. Each arrival or departure updated that list.
Minecraft checked current bounding boxes and collision rules on each query

The local A/B used one fresh JVM per build, the same pack and the same timing window as the TNT-only test.
Times are medians in ms per push. A used the TNT-only shortcut. B also filtered mixed sections

| Setup | Lookup A | Lookup B | Total A | Total B |
| :---- | -------: | -------: | ------: | ------: |
| Free  |   225.92 |     0.40 |  245.05 |   14.05 |
| Wall  |   207.96 |     0.42 |  228.68 |   15.95 |

Both setups kept all 6,000 item checks and skipped every TNT pair check. Total allocations fell from
12.71 to 12.47 MB free and from 13.99 to 13.87 MB at the wall. The ordered state hashes matched in all
26 push pairs, including the cold start and count round. A GameTest moves two boats into the stack, checks
arrival order and position changes, then moves TNT out until the section goes back to the full scan

### Dropped items beside a TNT stack

When the last drop left a TNT stack, Takt released the list. The next drop made Takt walk the whole
section again on the next TNT collision query. Both `ItemEntity` and `PrimedTnt` inherit
`Entity.canBeCollidedWith`, which returns false in the local pack

We now count both exact classes together. A section with just TNT and drops needs no list. When those
two classes outnumber the remaining entities, Takt tracks the potential obstacles in section order.
Subclasses stay eligible. At a tie or below, we release the list and use the original scan

We repeated the local A/B without Lithium, this time with 64 full stacks of stone beside 3,000 TNT.
Each build ran in a fresh JVM. The table shows median ms per two-tick push over the last eight of 12 rounds.
A filtered TNT alone. B filtered TNT and drops

| Setup | Lookup A | Lookup B | Total A | Total B |
| :---- | -------: | -------: | ------: | ------: |
| Free  |     2.92 |     0.30 |   19.18 |   14.34 |
| Wall  |     2.35 |     0.32 |   17.69 |   16.24 |

The count round went from 384,000 item bounding box checks to zero in both setups. All 26 pairs matched
on the ordered state hashes. The drops stayed in place for timing. A separate GameTest moves a drop out
and back, checks ordinary entity queries and adds a solid item subclass that must still block TNT

### Ground lookup after a piston push

The next Spark profile attributed 7.6% of the server thread to `Level.getBlockState` in `Entity.move`.
In the full pack we counted 6,000 ground reads across two piston ticks with 3,000 primed TNT. All
6,000 were eligible on the open path. An obsidian stop left 3,000 eligible and 3,000 horizontal
collisions. These counts exclude the separate speed factor reads

Primed TNT emits no movement sounds. Without a landing or collision, the horizontal push does not
use the ground state. The shortcut leaves the collision path and speed factor intact. A GameTest checks
the slowdown over soul sand and another checks the collision guard against obsidian

The probe switched only this guard in one JVM. After two warm-up pairs we measured two more A/B pairs
with fire beside the stack. The probe counted the calls that reached the original lookup and compared
position, velocity, fire ticks, fall distance and collision flags in push order. All hashes matched

| Setup | Pair |   Reads A / B | Move ms A / B |      Move bytes A / B |
| :---- | ---: | ------------: | ------------: | --------------------: |
| Free  |    1 |     6,000 / 0 |   4.82 / 5.17 | 7,092,000 / 6,948,000 |
| Stop  |    1 | 6,000 / 3,000 |   5.10 / 4.50 | 7,536,000 / 7,464,000 |
| Free  |    2 |     6,000 / 0 |   5.61 / 4.06 | 7,092,000 / 6,948,000 |
| Stop  |    2 | 6,000 / 3,000 |   4.51 / 8.82 | 7,536,000 / 7,464,000 |

Both pairs saved 24 bytes per skipped lookup. Time in `Entity.move` varied in both directions. Keep the
guard for the reduced lookup count and allocation

The single-axis contact path matched the ordered traversal and cancellation point for all 223,223 eligible
cases out of 299,992 inputs. Direct traversal took about 3.5 ns against 6 to 7.5 ns in the local loop.
The piston hook leaves the fall callback, removal check and speed factor read in place

## VMP player tracking

We pushed 3,000 primed TNT across an obsidian floor in the Nether with one Carpet player nearby.
The [full pack](../benchmarks/mod-versions.md#full-pack) uses VMP beta.7.239 with staging enabled.
VMP keeps new trackers in staging for 200 ticks. During that time the TNT bypasses the two player scans

In `NearbyEntityTracking.tick0` VMP first handles known trackers and removes those outside the player's
range. The second scan looks for additions. In 30 steady ticks it repeated 90,090 membership checks,
including 90,000 for the TNT. All 30 scans found zero additions

With `integration.vmp` enabled, VMP skips the second scan when the retained set has the same size as
the in-range set. Every retained tracker already passed the range check. If a tracker leaves and a new
one takes its place, the first pass removes the old tracker before the size comparison

For the A/B check we switched the shortcut on alternate ticks in one JVM. After 200 staging ticks and
60 more warm-up ticks, each variant ran for 30 ticks. The probe counted both scans, timed `tick0` and
hashed the TNT UUIDs in `handleTracker` order

| Shortcut | First scan | Repeat checks | Median tick0 |
| :------- | ---------: | ------------: | -----------: |
| Off      |     90,030 |        90,030 |      1.23 ms |
| On       |     90,030 |             0 |      1.17 ms |

All 60 ticks handled the same 3,000 TNT in the same order. With the shortcut on, VMP also handled the
initial batch, dropped 500 trackers after removal and picked up a later TNT addition. In the first half
of the comparison the median rose from 1.26 to 1.30 ms. In the second it fell from 1.20 to 1.16 ms.
The lookup count is reproducible. The timing varies across these short samples

The refactor skipped 90,030 scans in 30 ticks. We checked order across 60 steady ticks and again after
removing 500 TNT and adding one. Returning from the whole method would also skip later players and position updates

### VMP staging

The first 200 ticks use `tickStaging`. We alternated the section shortcut on consecutive ticks with
3,000 TNT and one Carpet player. After 60 warm-up ticks we sampled 50 ticks per variant. All 150,050
section checks per variant stayed in the same section. VMP reused the existing position on every
patched check. A change on any axis falls back to the original lookup

Median allocation per staging pass fell from 1,248,320 to 1,176,200 bytes. Median time moved from
0.948 to 0.938 ms. The final 25 samples per variant went from 0.793 to 0.811 ms

For section comparison, three shifted coordinates took 0.82 to 0.93 ns against 0.95 to 1.08 ns for XOR and
4.30 to 4.55 ns for packing. We use Minecraft's block-to-section shift and keep the existing SectionPos

## Movement queue with 2,304 (36 stacks) moving drops

We toggled only `mixin.entitymovement` in the [full pack](../benchmarks/mod-versions.md#full-pack). Each fresh JVM
ran 7,200 warm-up ticks and 2,400 measured ticks uncapped on three physical cores. The same saved world, probe and
Takt JAR ran in A/B then B/A order. Gameplay rules were off. JFR covered the measurement window

The [water channels](item-transport.md#moving-drops) kept all 2,304 drops moving through the measurement. Each run
recorded 5,529,600 movement additions. Peak occupancy was one in both windows and **no queue grew**. The smaller
backing array saves about 810 KiB across these drops with compressed references

### With queue tracing

CPU and allocations are process-wide per tick. The last column counts channel returns during measurement

| Run | Variant |    TPS | p95 / p99 / max (ms) | CPU (ms) |   MB | GC pauses / ms | Returns |
| --- | ------- | -----: | -------------------: | -------: | ---: | -------------: | ------: |
| 1   | Off     | 150.08 | 9.60 / 13.31 / 22.40 |     8.73 | 8.83 |    27 / 130.43 | 369,504 |
| 2   | On      | 157.18 |  8.63 / 9.54 / 11.89 |     7.10 | 8.70 |     17 / 47.52 | 368,640 |
| 3   | On      | 158.77 |  8.49 / 9.52 / 12.34 |     6.91 | 8.73 |     17 / 55.87 | 369,504 |
| 4   | Off     | 166.23 |  8.15 / 9.26 / 12.89 |     6.59 | 8.57 |     16 / 53.44 | 368,640 |

The first pair favored the smaller queue. In reverse order, the control was faster. Three of the four longest ticks
overlapped GC. The first control had five G1 mixed collections, with an 8.20 ms pause in its 22.40 ms tick

Of the 100 ticks at or above p99, 38 overlapped GC. Of the remaining 62, 55 fell on the five-tick phase with the most
command samples. The test teleports items back to the source every five ticks. JFR sampled `TeleportCommand` and
`Entity.sendTeleportTransitionToPlayers` during that phase. Its median took 7.66 to 8.06 ms across the four runs.
The other phases had medians of 5.08 to 6.33 ms without GC

### Without queue tracing

All four runs returned 368,640 items. The smaller queue was slower in both pairs, by 8.6% and 0.4% in TPS.
The second pair had a 24.14 ms GC pause inside the 33.95 ms maximum with the smaller queue

| Run | Variant |    TPS | p95 / p99 / max (ms) | CPU (ms) |   MB | GC pauses / ms | Returns |
| --- | ------- | -----: | -------------------: | -------: | ---: | -------------: | ------: |
| 1   | Off     | 164.74 |  8.06 / 9.31 / 12.28 |     6.91 | 9.01 |     17 / 47.94 | 368,640 |
| 2   | On      | 150.49 | 9.35 / 12.79 / 31.58 |     7.15 | 8.67 |     15 / 52.20 | 368,640 |
| 3   | On      | 157.41 | 8.78 / 10.96 / 33.95 |     7.34 | 8.72 |     19 / 77.63 | 368,640 |
| 4   | Off     | 158.10 |  8.40 / 9.73 / 13.21 |     6.79 | 8.71 |     17 / 51.49 | 368,640 |

Of the 100 ticks at or above p99, 20 overlapped GC and 65 of the other 80 fell on the return phase. JFR recorded
103 command samples in that phase and 13 across the other four. The 31.58 ms tick had no GC pause or recorded
server-thread wait. Three samples showed command execution, a chunk lookup and fluid interaction. The cause of
that individual spike remains open

### Five Carpet players

The mixed workload had no channel returns. Queue occupancy still peaked at one with zero growth in either window.
Each walker reached 27 waypoints, the farmer harvested 240 wheat and the builder placed 240 blocks per run.
Husk kills varied (60, 58, 45, 57). Movement additions also varied, so the TPS comparison is less controlled

| Run | Variant |    TPS | p95 / p99 / max (ms) | CPU (ms) |   MB | GC pauses / ms |  Moves |
| --- | ------- | -----: | -------------------: | -------: | ---: | -------------: | -----: |
| 1   | Off     | 394.40 |  3.08 / 4.20 / 29.47 |     3.53 | 2.18 |      5 / 84.41 | 23,352 |
| 2   | On      | 379.53 |  3.39 / 4.66 / 16.90 |     4.27 | 2.18 |      8 / 61.78 | 19,863 |
| 3   | On      | 393.51 |  3.22 / 4.33 / 12.97 |     3.00 | 2.15 |      4 / 39.28 | 23,076 |
| 4   | Off     | 419.50 |  2.88 / 3.92 / 23.14 |     3.15 | 2.16 |      4 / 50.14 | 23,301 |

Three of the four maxima overlapped GC, including 25.91 ms of the 29.47 ms control tick. Of the 82 slow ticks
without GC, 71 fell on a single phase per run in a 40-tick cycle. The test checks and respawns the husk on that
interval. The timing matches, but the samples do not isolate the cost of the summon. The 12.97 ms peak in the
second enabled run had a single server sample in XaeroLib's player tick, too little to assign a cause

The queue saves retained memory. With tracing, the TPS difference changed sign between pairs. Without tracing,
both water runs with the smaller queue were slower. The mixed runs showed the same direction with different work
counts. Keep the existing capacity for now

## Water channel returns

The [moving drops](item-transport.md#moving-drops) scenario returns items to the source every five ticks.
With `mixin.entitymovement` on, we compared the original per-item function with a single count per row and
a direct teleport for each arrival. Both pairs matched the number of returns and kept 2,304 drops moving.
The batch variant checks the six rows twice, once for the count and once to select the teleport targets

An early version used absolute Y and Z in the teleport. This reset forward momentum and halved the number
of returns to 184,320. We discarded those timings. The revised command uses `positioned` for the target
and `tp @s ~ ~ ~` to preserve horizontal motion

| Run | Variant  |    TPS | p95 / p99 / max (ms) | CPU (ms) |   MB | GC pauses / ms | Returns |
| --- | -------- | -----: | -------------------: | -------: | ---: | -------------: | ------: |
| 1   | Batch    | 162.62 |  7.99 / 8.76 / 45.96 |     6.36 | 8.80 |     18 / 70.84 | 369,504 |
| 2   | Original | 164.61 |  8.10 / 8.89 / 13.04 |     6.85 | 8.82 |     17 / 47.70 | 369,504 |
| 3   | Original | 161.83 |  8.24 / 8.99 / 13.25 |     6.00 | 8.77 |     16 / 47.25 | 368,640 |
| 4   | Batch    | 164.37 |  8.02 / 8.73 / 12.46 |     6.62 | 8.62 |     16 / 43.99 | 368,640 |

The median return tick excluding GC fell from 7.82 to 7.73 ms and from 7.96 to 7.71 ms. The batch variant
lowered p99 in both pairs. TPS changed direction between pairs. We kept the batch version in the runner

The 45.96 ms tick included a 24.75 ms G1 remark pause, with 24.04 ms spent unloading classes. The code cache
threshold triggered the collection. JFR did not explain the rest of that tick. The other three peaks did
not overlap GC. Samples covered teleport notifications, entity selection and fluid checks

Across the four return traces, 18 of 4,614 server-thread samples included `sendTeleportTransitionToPlayers`.
Skipping the passenger list for items would only affect that part of the teleport. The return command runs
outside the movement queue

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

  A one-block horizontal rejection in `VoxelCrossing` matched the current predicate on 8,192 inputs per case,
  including the values immediately around one block. Four JVMs tested both orders. Long moves fell from
  5.77-6.39 ns/call to 4.06-4.49 ns/call. Short moves rose from 7.97-8.77 ns/call to 9.18-9.44 ns/call
  in every JVM. Keep the current guard

  Measure reuse of floored endpoint bounds in the two-cell fallback. Check exact boundaries and visitor aborts,
  resting and moving items, and mobs with larger boxes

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
