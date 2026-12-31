# Item transport

[Documentation index](../README.md) · [Stress scenarios](../benchmarks/README.md#run-a-stress-scenario)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

## Resting item block sweeps

Takt skips the block sweep when a drop fits in one air cell, the sweep stays in a loaded section and
no shape reaches the cell. It checks Lithium's oversized shape count or the section palette without Lithium.
Entity and world border checks still run

The [full-pack](../benchmarks/mod-versions.md#full-pack) test used 2,304 drops for 480 measured ticks.
Pairs list the control first. CPU and allocation cover the server thread per tick

| Check   | Order |    CPU (ms) |          MB |     p99 (ms) |
| ------- | ----- | ----------: | ----------: | -----------: |
| Counter | A/B   | 2.57 / 2.25 | 3.26 / 3.00 |  3.97 / 3.01 |
| Counter | B/A   | 2.70 / 2.38 | 3.42 / 3.07 |  4.79 / 5.04 |
| Palette | A/B   | 6.02 / 4.82 | 4.50 / 3.76 | 10.26 / 7.37 |
| Palette | B/A   | 7.03 / 4.36 | 4.53 / 3.56 | 12.87 / 6.62 |

Both shortcuts cut CPU and allocation. Lithium p99 rose in the reverse pair.
The longest enabled tick overlapped a GC pause, so the effect on tail latency remains unclear

## Resting drops

The broader patch showed no consistent gain in water. Takt dropped it

## Spacing and water currents

Spacing changed every tick across 288 water channels. Takt still tracks each drop separately

`mixin.watercurrent` skips one axis when opposing flows cancel. It falls back to Minecraft for falling
water, diagonals, open edges and chunk boundaries. With 2,304 drops, CPU fell 7.8% in A/B but rose
14.6% in B/A. The shortcut stays opt-in

## Water channel returns

Absolute coordinates reset momentum and halved returns. The runner batches returns with `positioned`
and `tp @s ~ ~ ~`, bypassing the [movement queue](entity-movement.md#movement-queue).
Batching cut median return time and p99 in both pairs, but TPS varied by order

## Item merge queries

Spreading drops beyond merge range raised queries from 936 to 8,640 over 960 ticks.
Even then, `ItemEntity.mergeWithNeighbours` took only 0.014 ms/tick.
Most section queries came from movement and collisions

## Sorter checks

The [sorter GameTests](../development.md#run-gametests) cover [block contacts](collisions.md) at the honey
edge and overflow mid-stack. With the inlet open, swapping outputs leaves one block in the barrel and two in
the hopper. The chest receives both buffered blocks and the next five-block stack
