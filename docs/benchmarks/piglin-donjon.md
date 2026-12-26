# Piglin Donjon structure index

[Benchmarks](README.md)

At one Piglin Donjon with 14,867 pieces, the index raised mean uncapped TPS from **39.4 to 534.8**.
It limits the search to pieces that intersect the chunk Minecraft checks for spawning

Both builds used the same spawning code, `mixin.spawning=true`, gameplay rules off and the
[full pack](mod-versions.md#full-pack) with C2ME 0.4.2-alpha.0.126. In the control, `StructureStartMixin`
returned no index, so Minecraft used the linear fallback

Each JVM loaded the same saved Nether region with `nova_structures:piglin_donjon` from Dungeons and Taverns 6.2.0.
One Carpet player stood at the first piece. After 1,600 warm-up ticks we ran six uncapped 400-tick sprints,
clearing nearby entities on the disposable copy between sprints to keep natural spawning active

## Results

TPS divides 2,400 ticks by total sprint time. A local probe timed one in 31 piece checks. Lookup times include
probe overhead. Natural spawn attempts varied across runs

| Order | Lookup |  Checks |    Hits | Mean lookup (µs) |    TPS | p99 / max (ms) | Server CPU ms/tick | JVM MB/tick |
| ----- | ------ | ------: | ------: | ---------------: | -----: | -------------: | -----------------: | ----------: |
| 1     | Linear | 878,329 | 105,581 |            74.06 |  34.25 |  42.16 / 52.17 |              28.32 |       0.936 |
| 2     | Index  | 873,859 | 105,356 |            0.404 | 530.98 |   3.08 / 47.05 |               1.56 |       0.868 |
| 3     | Index  | 875,870 | 104,750 |            0.381 | 538.54 |   2.64 / 20.79 |               1.54 |       0.793 |
| 4     | Linear | 871,378 | 105,226 |            57.27 |  44.48 |  31.85 / 48.25 |              21.71 |       0.859 |

At 2,500 fixed positions all runs returned 952 hits and matching hashes for piece hits and monster spawn lists.
Mean lookup time fell from 65.666 to 0.393 µs (99.4%). Mean p99 fell from 37.00 to 2.86 ms. JFR showed linear
search on the stack at both control peaks. The indexed peaks overlapped GC pauses of 44.59 and 16.53 ms

The saved region and timing probe are local. Use the same saved start for both builds in your world.
Record the structure ID, piece count and spawn checks. For a mixed workload, see the [full pack](full-pack.md)
