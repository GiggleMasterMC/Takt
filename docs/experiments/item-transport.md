# Item transport

[Documentation index](../README.md) · [Stress scenarios](../benchmarks/README.md#run-a-stress-scenario)

## Resting item block sweeps

Keep both shortcuts. Minecraft checks for collisions before deciding whether a grounded drop should move.
In a dry [full pack](../benchmarks/mod-versions.md#full-pack) trace, `Level.noCollision` appeared in 62 of 241
item tick samples. Constructing Lithium's block sweeper alone accounted for 24

For a drop in one air cell, the expanded sweep must fit in one loaded section. If no shape can extend into the cell,
skip the block sweep. Keep checking entities and the world border. Missing chunks, section edges and ambiguous
shapes use the regular sweep

- With Lithium, `integration.lithium` reads the section's oversized shape count. Lithium updates it when blocks change
  and counts moving pistons as oversized. A listener per stationary drop passed the placement test but raised server
  CPU from 2.57 to 2.77 ms/tick. The counter needs no per-item state. `getChunkNow` avoids C2ME's `getChunk` wrapper
- Without Lithium, `mixin.blockcontacts` checks the section palette

All runs kept 2,304 drops over 480 measured ticks after 600 warm-up ticks. Each pair shows control then shortcut,
regardless of launch order. CPU and allocation cover the server thread per tick

| Check   | Order |    CPU (ms) |          MB |     p99 (ms) |
| ------- | ----- | ----------: | ----------: | -----------: |
| Counter | A/B   | 2.57 / 2.25 | 3.26 / 3.00 |  3.97 / 3.01 |
| Counter | B/A   | 2.70 / 2.38 | 3.42 / 3.07 |  4.79 / 5.04 |
| Palette | A/B   | 6.02 / 4.82 | 4.50 / 3.76 | 10.26 / 7.37 |
| Palette | B/A   | 7.03 / 4.36 | 4.53 / 3.56 | 12.87 / 6.62 |

Each shortcut cut CPU and allocation against its own control. The first Lithium control disabled the integration in
the listener JAR. The reverse pair used the same final JAR and p99 rose. Its longest enabled tick overlapped a
14.08 ms GC pause. The short pairs leave the effect on Lithium's tail latency open

All 34 GameTests passed with and without Lithium. They cover the three honey sorters, 64 water channels, all six
section faces, a fence reaching up from below, a moving piston changing shape in place and a boat entering and leaving
the drop's box while the block check stays clear

## Resting drops

We removed the broader resting item patch. Across 900-tick runs with C2ME, Lithium and Incendium, mean tick time
varied more between runs than between builds. In water, the control ranged from 7.45 to 11.04 ms and the patch
from 7.75 to 9.33 ms. Allocation varied by workload. All four paired hopper checks collected seven items after
water reached a resting stack

## Spacing and water currents

Keep individual positions. We checked the spacing between adjacent drops in 288 straight channels 126,720 times.
It changed on every tick. Even within 0.001 block, only 30% matched and no match lasted over ten ticks.
All 155,808 in-water moves changed height. The probe excluded returns and disabled merging and pickup

Minecraft checks fluid interaction before and after each move. Neighbouring blocks determine the current, but the
push also depends on depth and velocity. `mixin.watercurrent` reads four neighbours in one loaded section. Matching
water states or matching walls that block flow cancel on one axis. The other two water levels give the direction.
Falling water, diagonals, open edges and chunk boundaries use the regular calculation

Requiring water on all four sides missed every glass channel. Redirecting the call to `FluidState.getFlow` matched
the original vector on all 323,316 shortcuts in 477,216 calls over 100 ticks. Wrapping it allocated extra references

Keep the shortcut opt-in. Unsynchronised runs returned 55,296 or 56,160 drops. Starting each fresh JVM with the
world frozen aligned all 72 return commands over 360 measured ticks. With 2,304 moving drops and 55,296 returns in
each run, server CPU fell 7.8% in A/B and rose 14.6% in B/A. TPS rose 3.4% and fell 19.1% respectively. Even the
controls differed by nearly 28 TPS

## Water channel returns

Keep the batch return in the runner. Every five ticks the command checks six rows twice, once to count arrivals and
once to teleport them. Absolute Y and Z reset forward momentum and halved returns to 184,320. We discarded those
timings. Using `positioned` and `tp @s ~ ~ ~` preserves horizontal motion

With `mixin.entitymovement` on, both methods kept 2,304 drops moving and matched returns within each pair
(369,504 and 368,640). Compared with the per-item function, batching cut median return time outside GC from 7.82
to 7.73 ms and 7.96 to 7.71 ms. Overall p99 fell in both pairs, but TPS changed direction. A 24.75 ms G1 remark
pause explains only part of the 45.96 ms peak

The command runs outside the [movement queue](entity-movement.md#movement-queue). Skipping the passenger list
would affect only `sendTeleportTransitionToPlayers`, present in 18 of 4,614 server samples

## Item merge queries

Keep the existing merge search. With 5,184 added drops and 8,640 item units retained over 960 ticks, spreading
groups beyond merge range raised queries from 936 to 8,640. The entire `ItemEntity.mergeWithNeighbours` call,
including counters, still took only 0.0140 ms/tick against 0.0095 ms/tick in dense groups. JFR without counters
sampled at most one merge per fixture. Most sampled section queries came from movement and collisions

## Sorter checks

Run the [sorter GameTests](../development.md#run-gametests) before changing [block contacts](collisions.md).
Check alignment at the honey edge and overflow when the first receiver fills mid-stack. Leave the inlet open during
the output swap. On the swap tick, one block belongs in the barrel and two in the hopper. The chest must receive
both buffered blocks and the next five-block stack
