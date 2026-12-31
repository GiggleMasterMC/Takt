# Server workloads

[Documentation index](../README.md) · [Full-pack benchmark](../benchmarks/full-pack.md)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

## Portal creation on loaded chunks

Reusing the current chunk in `mixin.portals` cut chunk requests by about 98% across four platforms.
Two unloaded sites in the first control shifted portals by one block. The test didn't time portal creation
Replacing the coordinate comparisons saved at most 0.27 ns per check

## Nearest selector with one result

None of 10,658 calls during Nether exploration and Incendium ghastling activity reached the sorter.
At most one candidate passed, so changing the sort would save no work

## Incendium frozen-score lookup

With 1,200 cows, skipping the Chilling Blade scan when no `in.frozen` score was positive cut selector
time from about 145 to under 1 µs/tick. Process CPU still rose in both pairs

## Mixed workloads

Each variant ran three times per pack. The smaller queue always ran second in the stripped pack.
The full pack rotated the order

| Variant                | Stripped p99 MSPT | Full p99 MSPT | Full CPU ms/tick | Full MB/tick |
| ---------------------- | ----------------: | ------------: | ---------------: | -----------: |
| Control                |             13.50 |         14.45 |            19.45 |         3.23 |
| Smaller movement queue |             16.48 |         12.50 |            18.54 |         3.25 |
| Direct Ichor lookup    |             16.11 |         13.53 |            21.15 |         3.29 |

Both alternatives raised p99 in the stripped pack and lowered it in the full pack. Direct Ichor reads
also raised full-pack CPU and allocation. Takt retains the existing queue and lookup

## Fabrolia on the modded 26.3 stack

[Fabrolia 3.2.6 alpha](https://github.com/DUzzL/fabrolia/releases/tag/f_3.2.6) failed to start with
LibJF 26.3.2 and Lithium 0.26.6. Testing required LibJF 26.3.1 and
[Lithium 0.26.2](https://github.com/DUzzL/fabrolia/blob/f_3.2.6/gradle.properties)

With two region workers, main-thread p95 fell on one Nether island but rose on three.
Process CPU rose 30% and 52% respectively. Polymer reported missing chunk packet context on a region
worker. Carpet players couldn't verify rendering

## Combat timing

Buff Mobs turned some one-hit husks into 30 HP targets and blocked the next summon.
The fixture excluded the buff and cleared old targets before measurement.
Moving the timer shifted the peak to the next attack interval. JFR sampled attacks, spawning and inventory checks

## Inventory checks after a hit

A separate filter map changed listener order. Rebuilding it after every Cauldron Concrete Powder grant
slowed the trigger. Takt now filters stable listeners in their original order

The datapack checked drops once a second. Only `mixin.inventory` varied. Times in ms

| Filter | Trigger median | Hit median | Hit p95 |
| ------ | -------------: | ---------: | ------: |
| Off    |          0.540 |       5.53 |    8.01 |
| On     |          0.146 |       5.63 |   22.48 |
| On     |          0.148 |       6.08 |   13.36 |
| Off    |          0.570 |       5.80 |    9.42 |

The filter stays opt-in. The trigger got faster but hit p95 rose in both pairs
