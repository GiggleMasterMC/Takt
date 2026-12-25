# Piglin Donjon structure index

[Benchmarks](README.md)

At one Piglin Donjon, the structure index raised uncapped throughput from **39.4 to 534.8 TPS**. The saved structure
had 14,867 pieces. The index let Minecraft check only the pieces that intersected the chunk it was testing

## What changed

We used a saved Nether region with `nova_structures:piglin_donjon` from Dungeons and Taverns 6.2.0.
The [pack](mod-versions.md#full-pack) ran C2ME 0.4.2-alpha.0.126 with `mixin.spawning=true` and gameplay rules off.
Both builds used the same spawning refactor

In the control, `StructureStartMixin` returned no index. That let us measure the existing linear fallback against
the index with the rest of the spawning patch active in both builds

## How we ran it

Each JVM started from the same world with one Carpet player at the first piece. After 1,600 warm-up ticks we measured
six uncapped 400-tick sprints. We cleared nearby entities on the disposable copy between sprints to keep natural
spawning active

TPS divides 2,400 ticks by the combined sprint time. A local probe timed one in 31 piece checks. The lookup column
includes the timing overhead

## Results

| Order | Lookup |  Checks |    Hits | Mean lookup (µs) |    TPS | p99 / max (ms) | Server CPU ms/tick | JVM MB/tick |
| ----- | ------ | ------: | ------: | ---------------: | -----: | -------------: | -----------------: | ----------: |
| 1     | Linear | 878,329 | 105,581 |            74.06 |  34.25 |  42.16 / 52.17 |              28.32 |       0.936 |
| 2     | Index  | 873,859 | 105,356 |            0.404 | 530.98 |   3.08 / 47.05 |               1.56 |       0.868 |
| 3     | Index  | 875,870 | 104,750 |            0.381 | 538.54 |   2.64 / 20.79 |               1.54 |       0.793 |
| 4     | Linear | 871,378 | 105,226 |            57.27 |  44.48 |  31.85 / 48.25 |              21.71 |       0.859 |

All four runs matched at **2,500 fixed positions**, including 952 hits. The hash of the hit results and monster spawn
lists matched across runs. Natural spawn attempts varied, with 871,378 to 878,329 piece checks per run

Across the two runs per setup, mean p99 fell from 37.00 to 2.86 ms. Mean lookup time fell from 65.666 to 0.393 µs, a
99.4% reduction. At 875,000 lookups that works out to about 57.46 seconds for linear search and
0.34 seconds for the index

JFR showed the linear search on the stack during both control peaks. The longest indexed ticks overlapped GC pauses
of 44.59 and 16.53 ms

The saved region and timing probe are local. For a comparison on your own world, record the structure ID, piece count
and spawn checks. Use the same saved start for both builds. See the [full-pack benchmark](full-pack.md) for a mixed
workload with and without Takt
