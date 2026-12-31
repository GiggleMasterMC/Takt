# Piglin Donjon structure index

[Benchmarks](README.md)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

At one Piglin Donjon with 14,867 pieces, the index raised mean uncapped TPS from **39.4 to 534.8**.
It limits the search to pieces that intersect the chunk Minecraft checks for spawning

The [full pack](mod-versions.md#full-pack) used C2ME 0.4.2-alpha.0.126 and `mixin.spawning=true`.
The control forced a linear search. Each JVM loaded the saved `nova_structures:piglin_donjon` from
Dungeons and Taverns 6.2.0 and ran six 400-tick sprints after 1,600 warm-up ticks

## Results

TPS covers 2,400 ticks. Lookup times include probe overhead on one in 31 checks.
Natural spawn attempts varied across runs

| Order | Lookup |  Checks |    Hits | Mean lookup (µs) |    TPS | p99 / max (ms) | Server CPU ms/tick | JVM MB/tick |
| ----- | ------ | ------: | ------: | ---------------: | -----: | -------------: | -----------------: | ----------: |
| 1     | Linear | 878,329 | 105,581 |            74.06 |  34.25 |  42.16 / 52.17 |              28.32 |       0.936 |
| 2     | Index  | 873,859 | 105,356 |            0.404 | 530.98 |   3.08 / 47.05 |               1.56 |       0.868 |
| 3     | Index  | 875,870 | 104,750 |            0.381 | 538.54 |   2.64 / 20.79 |               1.54 |       0.793 |
| 4     | Linear | 871,378 | 105,226 |            57.27 |  44.48 |  31.85 / 48.25 |              21.71 |       0.859 |

Mean lookup time fell 99.4%. JFR showed linear search at both control peaks and GC at both indexed peaks

The saved region and timing probe are local. For a mixed workload, see the [full pack](full-pack.md)
