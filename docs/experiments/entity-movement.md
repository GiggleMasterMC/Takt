# Entity movement

[Documentation index](../README.md) · [Queue tracing](../benchmarks/README.md#trace-movement-queues)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

## Movement queue

`mixin.entitymovement` starts each queue with ten slots, saving 810 KiB across 2,304 drops with compressed
references and 8-byte alignment. Growth to 100 records costs more, but no traced queue in the
[full pack](../benchmarks/mod-versions.md#full-pack) held more than one record

Return counts differed by 864 with tracing. Each untraced run returned 368,640 items

| Order | Stock TPS | Ten records TPS | Stock p99 (ms) | Ten records p99 (ms) |
| ----- | --------: | --------------: | -------------: | -------------------: |
| A/B   |    164.74 |          150.49 |           9.31 |                12.79 |
| B/A   |    158.10 |          157.41 |           9.73 |                10.96 |

The smaller queue lost throughput in both orders. Most slow ticks coincided with GC or the
[water channel return](item-transport.md#water-channel-returns). Five Carpet players also lost TPS without
channel returns, but combat and movement varied too much to isolate the queue's cost

## Per-entity visited blocks

A four-entry `LongOpenHashSet` saved 192 B per entity before growth but raised p99 in the channel test.
Longer runs disagreed. In mixed play, CPU fell but p99 and allocation rose, so Takt retains the existing capacity

## Empty mob sensors

Takt leaves both sensors unchanged. Even with 72 mobs in quiet pens, handling empty item and player results
after the queries took just 0.01060 ms/tick including probe overhead

## Mob sight sets

Sharing empty sets saved up to 400 B per mob. How many mobs retain unused sets remains unknown, so Takt uses
vanilla's sets

## Sine table

The smaller sine table used about 64 KiB instead of 256 KiB but raised median lookup time from 0.58 to
4.69 ns for random angles. Nearby angles also took longer. Takt retains the existing lookup. Lithium 26.3
already ships a compact table
