# Entity movement

[Documentation index](../README.md) · [Queue tracing](../benchmarks/README.md#trace-movement-queues)

## Movement queue

Keep the initial capacity of ten records in `mixin.entitymovement` to save heap space. With compressed
references and 8-byte alignment, the backing array takes 64 B instead of 424 B. That saves 810 KiB across 2,304 drops
before growth. At 100 records both arrays retain 424 B, but growing the smaller one costs 840 B in allocations
against 448 B for stock. Tests cover growth, folding at the limit, drain order, tail removal, block effects and teleport

In vanilla the queue peaked at zero for resting drops and one for moving drops, 320 chickens on their first fall
and five Carpet players. In the [full pack](../benchmarks/mod-versions.md#full-pack), the 2,304 moving drops added
5,529,600 records over 2,400 measured ticks after 7,200 warm-up ticks. With tracing on, no queue held more than one
record or grew. TPS changed direction between launch orders and returns differed by 864

Without tracing, each run returned 368,640 items. Both orders lost throughput with the smaller queue

| Order | Stock TPS | Ten records TPS | Stock p99 (ms) | Ten records p99 (ms) |
| ----- | --------: | --------------: | -------------: | -------------------: |
| A/B   |    164.74 |          150.49 |           9.31 |                12.79 |
| B/A   |    158.10 |          157.41 |           9.73 |                10.96 |

Of 100 ticks at or above p99, 20 overlapped GC and 65 of the other 80 fell on the
[water channel return](item-transport.md#water-channel-returns). The 33.95 ms maximum included a 24.14 ms GC pause.
The other enabled run peaked at 31.58 ms without GC or a recorded server wait. Three samples were too few to explain it

With five Carpet players and no channel returns, the smaller queue also lost TPS in both orders. Occupancy still
peaked at one. Both walkers reached 27 waypoints and the farmer and builder each completed 240 actions, but kills
ranged from 45 to 60 and movement counts varied. The runs give no reliable estimate of the queue's tick cost

## Per-entity visited blocks

Keep the existing capacity of each entity's `LongOpenHashSet`. A four-entry set saved 192 B per entity before
growth. Peak occupancy was zero for resting drops, two for moving drops and one for chickens. All 169,984 visit
decisions matched across 10,000 clears, including repeated keys, zero and growth

With 73,728 channel passes per run, p99 rose from 24.38 to 27.77 ms. A longer repeat also raised median p99,
but the pairs disagreed and one run had 864 extra passes. In mixed play, action counts matched and CPU fell, but
p99 rose from 13.80 to 15.27 ms and process allocation rose from 3.45 to 3.73 MB/tick

## Empty mob sensors

Keep the item and player sensors. With 24 villagers, 24 piglins and 24 allays in separate Nether pens, each sensor
returned 1,728 empty results in 480 quiet ticks. Together they spent 0.01060 ms and allocated 3,773 B per tick after
the queries, including memory clears and probe overhead. With players and items only near the villagers, that cost
fell to 0.00337 ms/tick. With all pens occupied there were no empty results to skip

## Mob sight sets

Keep vanilla's sets. Sharing empty sets saved 400 B before the first result and 200 B with only visible results.
Cache hit timings overlapped. We don't know how many mobs retain unused sets

## Sine table

Keep the existing lookup. Folding the table from 256 KiB to about 64 KiB preserved every entry with a special
value at half a turn. Both functions matched on 2,097,152 more angles and numeric edge cases. Across three JVMs,
median lookup time rose from 0.61 to 1.07 ns for nearby angles and from 0.58 to 4.69 ns for random angles.
Lithium 26.3 already ships a compact table
