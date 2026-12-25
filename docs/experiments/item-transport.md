# Item transport

[Documentation index](../README.md)

## Resting drops

Modded 26.3 with C2ME, Lithium and Incendium, 2,304 drops over 900 ticks per run. Mean MSPT ranges (control /
candidate) were 2.61 to 4.53 / 2.87 to 3.76 on dry Overworld terrain, 3.30 to 5.43 / 3.64 to 5.06 in the Nether and
7.45 to 11.04 / 7.75 to 9.33 in water. All four paired hopper checks collected seven items after adding water to a
resting stack

Removed. Run variance exceeded the build difference and allocation results varied by workload

## Moving drops

Full pack, both orders, one changed class. All four 400-tick runs kept 2,304 moving entities, matched 61,632 channel
passes and timed the same return commands

Allocations are process-wide

| Variant | p95 / p99 MSPT | CPU ms/tick | Allocated MB/tick | GC pauses / time | Heap after GC |
| ------- | -------------: | ----------: | ----------------: | ---------------: | ------------: |
| Stock   |  14.67 / 20.51 |       19.80 |             10.99 |    4.5 / 36.5 ms |       822 MiB |
| Compact |  11.56 / 14.14 |       16.56 |             10.38 |    2.5 / 48.1 ms |       826 MiB |

Both pairs lowered allocation and tick tails. Sampled long-array allocation in the moving path fell from about 454 to
245 MiB/run. With 320 chickens in both orders, median p95 rose from 3.64 to 4.20 ms. A half-block height guard still
saved 0.61 MB/tick in water, but p99 rose from 15.71 to 16.89 ms and flock p95 from 4.03 to 4.31 ms. Both variants
remain archived

## Spacing and water currents

We recorded 160 ticks with 2,304 drops in 288 straight channels. After the first 60 ticks, we compared adjacent
items in the same lane when both remained in the water. We excluded returns to the source. None of the 126,720
pair observations kept the exact spacing. With a tolerance of 0.001 block, 30% matched for at most ten ticks
in a row. The scenario disables merging and pickup

All 155,808 in-water movements changed the vertical position. The current vector depends on the surrounding
blocks, while the push also depends on immersion depth and velocity. Minecraft checks fluid interaction before
and after moving the item. In 100 steady ticks, the probe counted 477,216 flow lookups at 132,480 distinct
block and tick combinations

The `mixin.watercurrent` prototype reads the four neighbours in one loaded section. Two matching water
states or two matching walls that block fluid flow cancel on one axis. When both neighbours on the other
axis are water, the level difference gives the direction. The regular calculation handles falling water,
diagonal currents, open edges and chunk boundaries

The first version required water on all four sides and missed every lookup in the glass channels. Accounting
for the walls reduced calls to `FluidState.getFlow` to 153,900 in the same 100-tick window. The first
implementation allocated extra MixinExtras local references, so we tested a direct redirect at the call site

The direct version matched the original vector on all 323,316 shortcut hits out of 477,216 calls.
The [full pack](../benchmarks/mod-versions.md#full-pack) ran 480 warm-up and 360 measured ticks uncapped
per JVM. All runs retained 2,304 moving items. The control recorded 55,296 returns and the direct version
recorded 56,160. The return function runs every five ticks, so the two windows covered different work

| Variant | TPS | Server CPU ms/tick | Server MB/tick | p99 ms | Returns |
| --- | ---: | ---: | ---: | ---: | ---: |
| Control | 138.07 | 6.64 | 8.43 | 13.44 | 55,296 |
| Four water neighbours | 136.48 | 6.90 | 8.73 | 14.71 | 56,160 |
| Glass walls with WrapOperation | 146.31 | 6.60 | 9.15 | 13.90 | 55,296 |
| Glass walls with Redirect | 145.74 | 6.21 | 8.11 | 14.00 | 56,160 |

### Synchronized returns

The runner froze the world before spawning the drops. All four runs started at elapsed game tick zero and
reached ticks 481 and 842 at the two sprint boundaries. Each sprint had one extra transition tick outside
the measurement. Neither transition coincided with a return. Each run measured 360 ticks with 72 scheduled
returns, 55,296 returned drops and all 2,304 items moving at both boundaries

| Order | Shortcut | TPS | Server CPU ms/tick | Server MB/tick | p99 ms | Max ms | Max without GC ms |
| ----- | -------- | -----: | -----------------: | -------------: | -----: | -----: | ----------------: |
| A/B   | Off      | 150.46 |               6.21 |           8.52 |  12.42 |  28.38 |             12.92 |
| A/B   | On       | 155.63 |               5.73 |           8.61 |  11.01 |  38.10 |             11.01 |
| B/A   | On       |  99.30 |               8.16 |           9.17 |  36.08 |  79.96 |             59.10 |
| B/A   | Off      | 122.76 |               7.12 |           8.52 |  21.15 |  29.47 |             21.70 |

Keep `mixin.watercurrent` opt-in. The shortcut cut server CPU by 7.8% in A/B and raised it by 14.6% in B/A.
Throughput rose by 3.4% in A/B and fell by 19.1% in B/A. All four runs used fresh JVMs and identical JARs.
The control alone varied from 150.46 to 122.76 TPS, so the size of the shortcut's effect remains uncertain

## Item merge queries in dense and spread drops

Both layouts added 5,184 single drops over 960 measured ticks after 600 warm-up ticks and retained all 8,640 item units.
Each wave used 36 dense groups or split each group into four beyond merge range

| Layout | Merge queries | Returned candidates | Successful merges | Merge query and apply time |
| ------ | ------------: | ------------------: | ----------------: | -------------------------: |
| Dense  |           936 |               5,688 |             5,112 |         0.0095 ms per tick |
| Spread |         8,640 |              10,368 |             5,184 |         0.0140 ms per tick |

Times cover all of `ItemEntity.mergeWithNeighbours`, including counters. Two clock reads cost about 28 to 30 ns in
isolation. Uninstrumented JFR sampled at most one merge per fixture. Movement and collision accounted for most sampled
`EntitySection.getEntities` calls under `ItemEntity.tick`. Revisit a packed candidate buffer if profiles show more merge
queries or larger candidate lists

## Sorter checks

Run the [sorter GameTests](../development.md#run-gametests) before changing contact checks. Check alignment on the
honey edge and overflow when the first receiver fills mid-stack. Leave the inlet open during the output swap. Check
for one block in the barrel and two in the hopper on the swap tick. The chest must receive the two buffered blocks
and the next five-block stack

See [contact sets and movement queues](entity-ticks.md#contact-set-and-queue-together) for the combined trials

## Resting item block sweeps

In the existing full-pack dry trace, 62 of 241 server-thread samples under `ItemEntity.tick` included
`Level.noCollision`. Lithium spent 38 of those samples in the block check, 19 in hard entity checks and
five at the world border. The block check constructed a `ChunkAwareBlockCollisionSweeperVoxelShape` on
each call. Its constructor accounted for 24 samples. The corresponding water trace had 69 of 897 item
tick samples in `noCollision`

Minecraft checks for collisions before deciding whether to move a grounded item this tick. For a drop in one air
cell, the expanded sweep must fit in one loaded section. Takt can then rule out the block sweep if no shape in
that section extends into the cell. The normal entity and world border checks still run

Without Lithium, `mixin.blockcontacts` checks the section palette. With Lithium, `integration.lithium` reads
the oversized shape count. Lithium updates the count on block changes by XORing the old and new flags.
Moving pistons have dynamic shapes and count as oversized. The regular sweep handles section edges, missing
chunks and ambiguous shapes

The experimental vicinity cache was off in the default Lithium setup. A direct section listener per stationary
drop passed the placement test but increased server CPU in the short run. The section count needs no per-item
state. The final lookup uses `getChunkNow` after eight of nine samples in the first count implementation reached
C2ME's `getChunk` wrapper

### With Lithium

The [full pack](../benchmarks/mod-versions.md#full-pack) ran 2,304 resting drops in fresh JVMs. Each run used
600 warm-up ticks and 480 measured ticks uncapped. Every run retained all drops. The control used
`integration.lithium=false`. The first control used the listener prototype JAR with the integration disabled.
The reverse pair used the same final JAR for both runs and changed only `integration.lithium`

| Variant                        |    TPS | Server CPU ms/tick | Server MB/tick | p99 ms | Max ms |
| ------------------------------ | -----: | -----------------: | -------------: | -----: | -----: |
| Control                        | 371.36 |               2.57 |           3.26 |   3.97 |  16.69 |
| Direct check and listener      | 340.67 |               2.77 |           2.75 |   4.32 |  23.35 |
| Section count                  | 423.18 |               2.18 |           2.82 |   3.00 |  17.81 |
| Section count with getChunkNow | 415.26 |               2.25 |           3.00 |   3.01 |  15.25 |

The final shortcut reduced server CPU and allocation in both orders. The reverse pair had a higher p99
with the shortcut. Its longest tick overlapped a 14.08 ms GC pause. The control had no GC pause in its
longest tick. The two short pairs leave the effect on tail latency open

| B/A order | TPS | Server CPU ms/tick | Server MB/tick | p99 ms | Max ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Section count with getChunkNow | 353.61 | 2.38 | 3.07 | 5.04 | 16.97 |
| Control | 346.09 | 2.70 | 3.42 | 4.79 | 5.21 |

### Without Lithium

We copied the same fixture without the Lithium JAR. The control disabled only the new `CollisionGetterMixin`
in the local test JAR. Each run used 600 warm-up ticks and 480 measured ticks uncapped. All four retained all
2,304 drops

| Variant | TPS | Server CPU ms/tick | Server MB/tick | p99 ms | Max ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Control | 161.57 | 6.02 | 4.50 | 10.26 | 22.61 |
| Palette | 200.49 | 4.82 | 3.76 | 7.37 | 30.23 |

The original block sweep appeared in 76 of 278 server samples in the control and 12 of 222 with the shortcut.
The longest ticks overlapped GC pauses of 13.98 and 24.93 ms respectively

| B/A order | TPS | Server CPU ms/tick | Server MB/tick | p99 ms | Max ms |
| --- | ---: | ---: | ---: | ---: | ---: |
| Palette | 216.45 | 4.36 | 3.56 | 6.62 | 22.59 |
| Control | 127.16 | 7.03 | 4.53 | 12.87 | 22.85 |

The reverse pair reused both original JARs. The longest ticks overlapped GC pauses of 17.84 and 15.65 ms
respectively. The palette reduced server CPU, allocation and p99 in both orders. The longest tick outside
GC fell from 11.13 to 7.66 ms in A/B and from 13.45 to 8.80 ms in B/A

Keep both paths. The pack with Lithium had lower absolute tick costs. The short comparisons show the
direction of the CPU change in this workload and give two different estimates of its size

All 34 GameTests passed with and without Lithium. The tests cover the three honey sorters, 64 water channels,
all six section faces and a fence extending from the section below. A moving piston changes the collision
shape while the block stays in place. A boat enters and leaves the same drop box while its block check stays clear

## Next tests

Test chunk readiness, new water, the border, pickup delay and item age. For a long sorter, count repeated block
and fluid reads. Verify movement, stack merging,
pickup order and hopper timing

- **Farm timing and lighting**

  Reproduce an expensive farm first. Check hopper throughput, observer and piston pulse order, lighting at chunk borders
  and behavior after save and reload.
  [Alternate Current](https://github.com/SpaceWalkerRS/alternate-current/blob/main/README.md#how-does-it-work) ·
  [ScalableLux](https://github.com/RelativityMC/ScalableLux/blob/ver/26.3.0/TECHNICAL_DETAILS.md)
