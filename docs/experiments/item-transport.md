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

## Next tests

Vanilla phases ground movement over four ticks. Count block, hard-entity and border checks in `ItemEntity.noCollision`
before the first move. Check Lithium's `VicinityCache` and section change trackers for an unchanged-region check

Test chunk readiness, new water, pistons, moving colliders, the border, pickup delay and item age. A resting drop can
still meet a moving collider. For a long sorter, count repeated block and fluid reads. Verify movement, stack merging,
pickup order and hopper timing

- **Farm timing and lighting**

  Reproduce an expensive farm first. Check hopper throughput, observer and piston pulse order, lighting at chunk borders
  and behavior after save and reload.
  [Alternate Current](https://github.com/SpaceWalkerRS/alternate-current/blob/main/README.md#how-does-it-work) ·
  [ScalableLux](https://github.com/RelativityMC/ScalableLux/blob/ver/26.3.0/TECHNICAL_DETAILS.md)
