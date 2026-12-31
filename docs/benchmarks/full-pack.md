# Full modpack with and without Takt

[Benchmarks](README.md)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

With five Carpet players and [152 mod JARs](mod-versions.md#full-pack), Takt raised uncapped TPS by **7.5% and 8.5%**
in the [follow-up](#worst-tick-follow-up). In both pairs p99 fell, but the longest tick took more time with Takt

## Setup

Minecraft 26.3 ran on Fabric Loader 0.20.1 and Java 25 with three Ryzen 7 7800X3D cores and an 8 GiB heap.
Two players walked routes while three others fought husks, harvested wheat and placed blocks

Each pair compared Takt defaults against a server without Takt. The second pair reversed the order.
JFR covered each 2,400-tick sprint. Workload counts include the measurement boundaries

## Worst tick follow-up

The [7,200-tick warm-up](#warm-up-comparison) rerun used the updated probe, spawning refactor
and failed save cleanup fix. No measured tick exceeded 50 ms. Kill counts varied

### Default JVM settings

Each run recorded 240 harvests and 240 placements. CPU and Server show process and server thread ms/tick.
MB shows JVM allocation per tick

| Run | Takt |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | ---- | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   | Off  | 386.75 | 2.33 / 2.94 / 4.32 / 21.66 | 3.96 |   2.51 | 2.346 |    60 |
| 2   | On   | 415.73 | 2.15 / 2.85 / 4.13 / 24.86 | 3.07 |   2.11 | 2.291 |    56 |
| 3   | On   | 423.76 | 2.09 / 2.92 / 4.14 / 19.67 | 3.48 |   2.29 | 2.159 |    60 |
| 4   | Off  | 390.42 | 2.30 / 3.11 / 4.35 / 13.90 | 3.61 |   2.47 | 2.351 |    59 |

Takt used less CPU and allocated less per tick, but both maxima rose. All four peaks overlapped GC.
The p99 column counts ticks at or above p99 that overlapped a pause

| Run | Tick | Peak GC phase | Pause (ms) | GC total (ms) | p99 with GC | Max without GC (ms) |
| --- | ---: | ------------- | ---------: | ------------: | ----------: | ------------------: |
| 1   | 7546 | Remark        |      16.36 |            74 |      7 / 25 |                6.26 |
| 2   | 7675 | Evacuation    |      21.79 |            38 |      4 / 25 |                6.55 |
| 3   | 7915 | Evacuation    |      14.50 |            65 |      5 / 25 |                7.00 |
| 4   | 7496 | Evacuation    |      11.10 |            32 |      4 / 25 |                6.35 |

Class unloading overlapped the first peak and young collections overlapped the other three.
Outside GC the maxima rose by less than 1 ms with Takt

### GC diagnostics

Lowering `-XX:MaxTenuringThreshold` from 15 to 8 moved some copying into warm-up.
Values show the longest tick in ms. Run 2 with G1 logs recorded one extra harvest and placement

| Recording or setting | A / B    | 1 (A) | 2 (B) | 3 (B) | 4 (A) |
| -------------------- | -------- | ----: | ----: | ----: | ----: |
| G1 age and copy logs | Off / On | 18.91 | 25.01 | 10.52 | 14.70 |
| G1 logs, age 8       | Off / On | 18.29 |  9.64 |  8.19 | 18.96 |
| JFR from startup     | Off / On | 10.11 | 16.01 | 38.06 | 24.60 |
| Takt on, vary age    | 15 / 8   |  8.92 |  9.78 | 18.34 | 19.16 |

The lower limit raised allocation with no consistent improvement in peak ticks. The benchmark keeps
JVM defaults. JFR showed no GC pause or server thread wait during the unexplained 38.06 ms tick

## Warm-up comparison

With Takt 0.1.5, process CPU and median p99 rose after 1,200 warm-up ticks but fell after 7,200.
Each setup ran twice

### 1,200 warm-up ticks

| Order | Takt | p50 / p95 / p99 (ms) | Max (ms) | Process CPU ms/tick | JVM MB/tick | GC pauses / total |
| ----- | ---- | -------------------: | -------: | ------------------: | ----------: | ----------------: |
| 1     | Off  |   2.54 / 3.85 / 5.56 |    30.52 |                5.42 |       2.294 |      6 / 62.91 ms |
| 2     | On   |   2.39 / 3.59 / 5.24 |    26.76 |                5.48 |       2.117 |      4 / 76.74 ms |
| 3     | On   |   2.49 / 4.46 / 6.15 |    39.06 |                6.11 |       2.126 |     5 / 101.60 ms |
| 4     | Off  |   2.60 / 3.83 / 5.41 |    15.74 |                5.74 |       2.330 |      4 / 34.45 ms |

Controls recorded one extra harvest and placement. Allocation fell in both pairs.
Three consecutive slow ticks in run 3 had no GC pause or clear cause

### Longer warm-up and thread CPU

Controls killed 57 and 59 husks versus 60 with Takt. The final control restarted after an early player check.
CPU in ms/tick

| Order | Takt | p50 / p95 / p99 (ms) | Max (ms) | Process CPU | Server CPU | C2 CPU | JVM MB/tick |
| ----- | ---- | -------------------: | -------: | ----------: | ---------: | -----: | ----------: |
| 1     | Off  |   2.52 / 3.66 / 4.87 |     9.78 |        3.77 |       2.76 |   0.68 |       2.390 |
| 2     | On   |   2.13 / 2.78 / 4.00 |    13.25 |        2.99 |       2.25 |   0.41 |       2.148 |
| 3     | On   |   2.15 / 2.76 / 4.03 |    23.01 |        3.26 |       2.30 |   0.59 |       2.274 |
| 4     | Off  |   2.35 / 2.98 / 4.26 |    11.45 |        3.83 |       2.51 |   0.96 |       2.370 |

Median server thread CPU fell from 2.64 to 2.27 ms/tick. Variation in C2 compiler time exceeded
the short runs' CPU difference. Those runs lacked thread counters, so the cause remains open

## Run the comparison

Follow the [benchmark setup](README.md#compare-builds-under-load) with `--without-takt --variant takt=/bench/takt.jar`
and `--sprint --repeats 2 --jfr`. Give each warm-up length its own output directory

The original world has SHA-256 `07e36246e9b76232ca77dc834292dfbca951779dacd69a2a14d613bdf4779ac3`. The world and
custom JARs are local. Record your own fixture hash and mod versions when comparing builds
