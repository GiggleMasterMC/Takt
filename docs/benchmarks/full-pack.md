# Full modpack with and without Takt

[Benchmarks](README.md)

With five Carpet players and [152 mod JARs](mod-versions.md#full-pack), Takt raised uncapped TPS by **7.5% and 8.5%**
in the [follow-up](#worst-tick-follow-up). In both pairs p99 fell, but the longest tick took more time with Takt

## Setup

We ran Minecraft 26.3, Fabric Loader 0.20.1 and Java 25 on a Ryzen 7 7800X3D. Each fresh JVM used three physical cores
(0, 2, 4), an 8 GiB heap limit and the same world. Two players walked separate routes. The others fought husks,
harvested wheat and placed blocks. Each walker reached 27 waypoints per run

We ran the control and Takt, then reversed the order. Both used the same tick probe. Takt ran with default patches
and `rule.netherfarm=false`. JFR covered the 2,400 measured ticks of each `tick sprint`. The runner reads workload
counts outside the probe, so they include work at the measurement boundaries

## Worst tick follow-up

We repeated the [7,200-tick warm-up](#warm-up-comparison) with updated probe and Takt builds.
Takt included the spawning refactor and failed save cleanup fix. Queue tracing stayed off. No measured tick exceeded
50 ms. Harvests and placements matched within each run, but kill counts varied

### Default JVM settings

Each run recorded 240 harvests and 240 placements. CPU and Server show process and server thread ms/tick.
MB shows JVM allocation per tick

| Run | Takt |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | ---- | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   | Off  | 386.75 | 2.33 / 2.94 / 4.32 / 21.66 | 3.96 |   2.51 | 2.346 |    60 |
| 2   | On   | 415.73 | 2.15 / 2.85 / 4.13 / 24.86 | 3.07 |   2.11 | 2.291 |    56 |
| 3   | On   | 423.76 | 2.09 / 2.92 / 4.14 / 19.67 | 3.48 |   2.29 | 2.159 |    60 |
| 4   | Off  | 390.42 | 2.30 / 3.11 / 4.35 / 13.90 | 3.61 |   2.47 | 2.351 |    59 |

Takt used less CPU and allocated less per tick in both pairs. The maximum rose by 3.20 and 5.77 ms.
All four peaks overlapped GC. The p99 column counts ticks at or above p99 that overlapped a pause

| Run | Tick | Peak GC phase | Pause (ms) | GC total (ms) | p99 with GC | Max without GC (ms) |
| --- | ---: | ------------- | ---------: | ------------: | ----------: | ------------------: |
| 1   | 7546 | Remark        |      16.36 |            74 |      7 / 25 |                6.26 |
| 2   | 7675 | Evacuation    |      21.79 |            38 |      4 / 25 |                6.55 |
| 3   | 7915 | Evacuation    |      14.50 |            65 |      5 / 25 |                7.00 |
| 4   | 7496 | Evacuation    |      11.10 |            32 |      4 / 25 |                6.35 |

In run 1, G1 spent 15.61 ms unloading classes during remark. Young collections overlapped the other three peaks.
The ticks on either side took under 6 ms. Outside GC, the maxima rose by 0.29 and 0.65 ms with Takt

### GC diagnostics

Lowering `-XX:MaxTenuringThreshold` from 15 to 8 moved copy work into warm-up in one test. With Takt on in every
run, the lower limit raised the peak in one pair and lowered it in the other. We kept the JVM defaults

Each row shows the longest measured tick in ms for each run. All runs recorded 240 harvests and placements
except run 2 with G1 logs, which recorded 241 of each

| Recording or setting | A / B    | 1 (A) | 2 (B) | 3 (B) | 4 (A) |
| -------------------- | -------- | ----: | ----: | ----: | ----: |
| G1 age and copy logs | Off / On | 18.91 | 25.01 | 10.52 | 14.70 |
| G1 logs, age 8       | Off / On | 18.29 |  9.64 |  8.19 | 18.96 |
| JFR from startup     | Off / On | 10.11 | 16.01 | 38.06 | 24.60 |
| Takt on, vary age    | 15 / 8   |  8.92 |  9.78 | 18.34 | 19.16 |

- With G1 logs, 64.0 MiB of objects reached age 15 in run 2, versus 26.2 and 24.9 MiB in the controls. The slowest
  worker spent 17.81 of 22.33 ms copying objects at the next collection. In run 3, 66.2 MiB moved before measurement
- At age 8, warm-up pauses reached 83.78 and 73.93 ms with Takt. Both controls still unloaded classes during measurement
- With the default age limit and JFR from startup, the largest groups aged ten or older were in the controls.
  Concurrent marking overlapped the unexplained 38.06 ms tick. JFR recorded no GC pause or server thread wait
- With Takt on, age 8 raised allocations in both pairs with little change in TPS. The 18.34 ms peak had no GC pause.
  The 19.16 ms peak included a 15.61 ms G1 remark

## Warm-up comparison

With Takt 0.1.5 and 1,200 warm-up ticks, median p99 rose from 5.49 to 5.70 ms and process CPU from 5.58 to
5.79 ms/tick. After 7,200 warm-up ticks, median p99 fell from 4.56 to 4.02 ms and process CPU from 3.80 to
3.13 ms/tick. Each median covers two runs per setup

### 1,200 warm-up ticks

| Order | Takt | p50 / p95 / p99 (ms) | Max (ms) | Process CPU ms/tick | JVM MB/tick | GC pauses / total |
| ----- | ---- | -------------------: | -------: | ------------------: | ----------: | ----------------: |
| 1     | Off  |   2.54 / 3.85 / 5.56 |    30.52 |                5.42 |       2.294 |      6 / 62.91 ms |
| 2     | On   |   2.39 / 3.59 / 5.24 |    26.76 |                5.48 |       2.117 |      4 / 76.74 ms |
| 3     | On   |   2.49 / 4.46 / 6.15 |    39.06 |                6.11 |       2.126 |     5 / 101.60 ms |
| 4     | Off  |   2.60 / 3.83 / 5.41 |    15.74 |                5.74 |       2.330 |      4 / 34.45 ms |

The fighter killed 60 husks per run. Controls recorded 241 harvests and placements each, Takt 240. Allocations fell and
CPU rose in both pairs. p99 improved only in the first. In run 3, ticks 3174 to 3176 took 39.06, 37.15 and
24.58 ms without GC. JFR sampled chunk ticking, block data serialization, collisions and spawning. The cause is unclear

### Longer warm-up and thread CPU

After 7,200 warm-up ticks, all runs recorded 241 harvests and placements. Controls killed 57 and 59 husks, Takt 60
in both runs. We restarted the last control from the saved world because the player check ran before the farmer joined.
CPU columns show ms/tick

| Order | Takt | p50 / p95 / p99 (ms) | Max (ms) | Process CPU | Server CPU | C2 CPU | JVM MB/tick |
| ----- | ---- | -------------------: | -------: | ----------: | ---------: | -----: | ----------: |
| 1     | Off  |   2.52 / 3.66 / 4.87 |     9.78 |        3.77 |       2.76 |   0.68 |       2.390 |
| 2     | On   |   2.13 / 2.78 / 4.00 |    13.25 |        2.99 |       2.25 |   0.41 |       2.148 |
| 3     | On   |   2.15 / 2.76 / 4.03 |    23.01 |        3.26 |       2.30 |   0.59 |       2.274 |
| 4     | Off  |   2.35 / 2.98 / 4.26 |    11.45 |        3.83 |       2.51 |   0.96 |       2.370 |

The probe measured process and server thread CPU. Windows `GetThreadTimes` measured user and kernel time per thread.
We matched native IDs to JFR events and JVM thread dumps. OS snapshots covered an extra 15 to 48 ms around the sprint.
Summed thread CPU matched process CPU within 15.63 ms

Median server thread CPU fell from 2.64 to 2.27 ms/tick. `C2 CompilerThread0` accounted for the largest difference
elsewhere (0.82 versus 0.50 ms/tick). C2 used 984 to 2,313 ms per sprint. That spread exceeds the 516 ms process CPU
difference in the short runs, which recorded compilation duration but lacked thread CPU counters. The cause of the
short-run CPU increase remains open

All four peaks overlapped G1. The pauses lasted 6.52, 10.10, 20.46 and 9.02 ms in run order. Without GC the longest
ticks took 7.98, 5.13, 5.01 and 5.37 ms

## Run the comparison

Follow the [benchmark setup](README.md#compare-builds-under-load) with `--without-takt --variant takt=/bench/takt.jar`
and `--sprint --repeats 2 --jfr`. Give each warm-up length its own output directory

The original world has SHA-256 `07e36246e9b76232ca77dc834292dfbca951779dacd69a2a14d613bdf4779ac3`. The world and
custom JARs are local. Record your own fixture hash and mod versions when comparing builds
