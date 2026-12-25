# Full modpack with and without Takt

[Benchmarks](README.md)

After 7,200 warm-up ticks, Takt cut p99 from **4.56 to 4.02 ms** and process CPU from **3.80 to 3.13 ms per tick**.
The longest tick increased in both pairs. With 1,200 warm-up ticks, p99 and process CPU both rose

## Setup

We ran Minecraft 26.3 on Fabric Loader 0.20.1 and Java 25. The [152 mod JARs](mod-versions.md#full-pack) included
Lithium 0.26.6,
C2ME 0.4.2-alpha.0.126, ModernFix 5.27.21-build.2, Carpet 26.3+v260915 and Spark 1.10.199. Both setups used the
same tick probe. The second added Takt 0.1.5 with its default patches and `rule.netherfarm=false`

Each run started from the same world on a Ryzen 7 7800X3D. We pinned the JVM to three physical cores (0, 2, 4)
and capped the heap at 8 GiB. Five Carpet players walked, fought husks, harvested wheat and placed blocks

We ran both orders with each warm-up length. Each measurement covered 2,400 uncapped ticks using `tick sprint`.
JFR recorded the measurement window

## Results

These are the medians of two runs per setup. The p99 column shows the tick time at the 99th percentile

| Warm-up | Takt |  Median |     p95 |     p99 | JVM MB/tick | Process CPU ms/tick |
| ------: | ---- | ------: | ------: | ------: | ----------: | ------------------: |
|   1,200 | Off  | 2.57 ms | 3.84 ms | 5.49 ms |        2.31 |                5.58 |
|   1,200 | On   | 2.44 ms | 4.03 ms | 5.70 ms |        2.12 |                5.79 |
|   7,200 | Off  | 2.43 ms | 3.32 ms | 4.56 ms |        2.38 |                3.80 |
|   7,200 | On   | 2.14 ms | 2.77 ms | 4.02 ms |        2.21 |                3.13 |

### 1,200 warm-up ticks

| Order | Takt | p50 / p95 / p99 (ms) | Max (ms) | Process CPU ms/tick | JVM MB/tick | GC pauses / total |
| ----- | ---- | -------------------: | -------: | ------------------: | ----------: | ----------------: |
| 1     | Off  |   2.54 / 3.85 / 5.56 |    30.52 |                5.42 |       2.294 |      6 / 62.91 ms |
| 2     | On   |   2.39 / 3.59 / 5.24 |    26.76 |                5.48 |       2.117 |      4 / 76.74 ms |
| 3     | On   |   2.49 / 4.46 / 6.15 |    39.06 |                6.11 |       2.126 |     5 / 101.60 ms |
| 4     | Off  |   2.60 / 3.83 / 5.41 |    15.74 |                5.74 |       2.330 |      4 / 34.45 ms |

Each walker reached 27 waypoints and the fighter killed 60 husks in every run. The control recorded 241 harvests and 241
placements per run. Takt recorded 240 of each. The runner reads these counters outside the tick probe, so the counts
include the measurement boundaries. Takt reduced allocations in both pairs. p99 fell in the first pair and rose in the
second. Process CPU rose in both pairs

In run 3, ticks 3174 to 3176 took 39.06, 37.15 and 24.58 ms. No GC pause overlapped those ticks. JFR sampled chunk
ticking, block data serialization, collision checks and natural spawning in that window. The samples leave the cause of
the spike open

### Longer warm-up and thread CPU

We repeated the sprints with 7,200 warm-up ticks per JVM.
We read process and server thread CPU from the tick probe and used Windows `GetThreadTimes` to measure user and kernel
time for each thread around the sprint. We matched native thread IDs to JFR events and JVM thread dumps. The OS
snapshots bracketed the probe by an extra 15 to 48 ms of wall time. Summed thread CPU matched the probe's process CPU
within 15.63 ms in every run

CPU columns show ms/tick

| Order | Takt | p50 / p95 / p99 (ms) | Max (ms) | Process CPU | Server CPU | C2 CPU | JVM MB/tick |
| ----- | ---- | -------------------: | -------: | ----------: | ---------: | -----: | ----------: |
| 1     | Off  |   2.52 / 3.66 / 4.87 |     9.78 |        3.77 |       2.76 |   0.68 |       2.390 |
| 2     | On   |   2.13 / 2.78 / 4.00 |    13.25 |        2.99 |       2.25 |   0.41 |       2.148 |
| 3     | On   |   2.15 / 2.76 / 4.03 |    23.01 |        3.26 |       2.30 |   0.59 |       2.274 |
| 4     | Off  |   2.35 / 2.98 / 4.26 |    11.45 |        3.83 |       2.51 |   0.96 |       2.370 |

Each walker reached 27 waypoints. Every run recorded 241 harvests and 241 placements. The fighter killed 57 and 59 husks
in the controls and 60 in both Takt runs. We restarted the last control from the saved world after the initial player
check ran before the farming bot joined

With the longer warm-up, median process CPU fell from 3.80 to 3.13 ms/tick with Takt, about 18% in these runs. The
server thread went from 2.64 to 2.27 ms/tick. Outside that thread, the largest difference came from
`C2 CompilerThread0`, at 0.82 versus 0.50 ms/tick. The longest tick in each pair was higher with Takt

The JVM was still compiling methods during all four measurements. The C2 thread used 984 to 2,313 ms of CPU per sprint.
That spread is larger than the 516 ms median process CPU difference in the short warm-up comparison. The short runs
recorded compilation durations in JFR. Direct thread CPU counters were available only for the longer runs, so the
earlier CPU increase remains unattributed

## Worst tick follow-up

The original long warm-up runs had a G1 pause in all four maxima. With Takt, the 13.25 and 23.01 ms ticks
included 10.10 and 20.46 ms of young collections. The two control peaks included 6.52 and 9.02 ms.
The longest ticks outside GC were 7.98 and 5.37 ms without Takt and 5.13 and 5.01 ms with Takt

We repeated the comparison with the same world and 152 mods, the current Takt and probe builds and the same
JVM limits. The Takt build included the spawning refactor and the failed save cleanup fix. Queue tracing was off.
Each series used four fresh JVMs, 7,200 warm-up ticks and 2,400 measured ticks per run, in A/B then B/A order

Each walker reached 27 waypoints in every run. Harvest and placement counts matched per run. Kills varied,
so the workloads were close but not identical. CPU columns are process and server thread ms/tick. MB is
process allocation per tick. No measured tick exceeded 50 ms

### Default JVM settings

| Run | Takt |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | ---- | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   | Off  | 386.75 | 2.33 / 2.94 / 4.32 / 21.66 | 3.96 |   2.51 | 2.346 |    60 |
| 2   | On   | 415.73 | 2.15 / 2.85 / 4.13 / 24.86 | 3.07 |   2.11 | 2.291 |    56 |
| 3   | On   | 423.76 | 2.09 / 2.92 / 4.14 / 19.67 | 3.48 |   2.29 | 2.159 |    60 |
| 4   | Off  | 390.42 | 2.30 / 3.11 / 4.35 / 13.90 | 3.61 |   2.47 | 2.351 |    59 |

All four runs recorded 240 harvests and placements. Takt improved TPS by 7.5% and 8.5%. The maximum rose
by 3.20 and 5.77 ms. The longest ticks without GC rose by 0.29 and 0.65 ms

| Run | Tick | Peak GC phase | Pause (ms) | GC total (ms) | p99 with GC | Max without GC (ms) |
| --- | ---: | ------------- | ---------: | ------------: | ----------: | ------------------: |
| 1   | 7546 | Remark        |      16.36 |            74 |      7 / 25 |                6.26 |
| 2   | 7675 | Evacuation    |      21.79 |            38 |      4 / 25 |                6.55 |
| 3   | 7915 | Evacuation    |      14.50 |            65 |      5 / 25 |                7.00 |
| 4   | 7496 | Evacuation    |      11.10 |            32 |      4 / 25 |                6.35 |

The first control spent 15.61 ms unloading classes during G1 remark. The other three peaks coincided with
young collections. The ticks immediately before and after the peak were under 6 ms
in every run. Both Takt runs allocated less per tick and had a longer single GC pause

### G1 age and copy logs

We repeated the comparison with detailed G1 logs. Harvests and placements were 240, 241, 240 and 240.
In the first Takt run, 64.0 MiB of live objects reached age 15. At the next collection, the old generation
grew by 68.3 MiB. The slowest worker spent 17.81 ms copying objects in a 22.33 ms pause. The two controls
had 26.2 and 24.9 MiB at age 15

| Run | Takt |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | ---- | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   | Off  | 397.90 | 2.25 / 2.95 / 4.33 / 18.91 | 3.65 |   2.37 | 2.338 |    57 |
| 2   | On   | 432.66 | 2.08 / 2.60 / 3.85 / 25.01 | 3.13 |   2.26 | 2.163 |    45 |
| 3   | On   | 408.03 | 2.18 / 3.12 / 4.38 / 10.52 | 3.26 |   2.36 | 2.156 |    56 |
| 4   | Off  | 382.88 | 2.37 / 3.03 / 4.42 / 14.70 | 3.57 |   2.53 | 2.358 |    45 |

In the second Takt run, a similar 66.2 MiB group moved into the old generation before measurement. The
maximum was 10.52 ms. The first control also had an 18.82 ms tick without GC. A C2 compilation of
`MinecraftServer.tickServer` overlapped that tick. The trace did not establish the cause

### Earlier promotion

We changed only `-XX:MaxTenuringThreshold` from 15 to 8, keeping the GC logging on. Harvests and placements
were 240 per run. The two Takt runs reached age eight with 67.1 and 63.5 MiB of survivors during warm-up

| Run | Takt |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | ---- | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   | Off  | 387.84 | 2.33 / 3.00 / 4.30 / 18.29 | 3.65 |   2.48 | 2.361 |    57 |
| 2   | On   | 416.14 |  2.17 / 2.82 / 4.06 / 9.64 | 3.51 |   2.36 | 2.186 |    57 |
| 3   | On   | 423.19 |  2.13 / 2.78 / 4.01 / 8.19 | 3.33 |   2.31 | 2.153 |    57 |
| 4   | Off  | 386.41 | 2.35 / 3.00 / 4.33 / 18.96 | 3.71 |   2.51 | 2.476 |    58 |

Both Takt maxima fell below 10 ms. The controls still had class unloading pauses during the sample.
The longest warm-up GC pauses with Takt were 83.78 and 73.93 ms. This test shifted the copy work earlier.
The setting was used only for diagnosis. We matched pauses to ticks by timestamp and excluded the 12.09 ms
remark before the last control sample from the measured total

### Recording from JVM startup

We kept the default age limit and recorded from JVM startup as well as during the sprint. All runs had 240
harvests and placements. The larger groups of surviving objects now appeared in the two controls. The largest
groups at age ten or above were 61.5, 25.0, 24.6 and 60.2 MiB in run order

| Run | Takt |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | ---- | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   | Off  | 382.74 | 2.36 / 3.23 / 4.69 / 10.11 | 3.54 |   2.49 | 2.479 |    51 |
| 2   | On   | 395.64 | 2.24 / 3.28 / 4.39 / 16.01 | 3.45 |   2.43 | 2.211 |    45 |
| 3   | On   | 397.67 | 2.25 / 2.90 / 4.43 / 38.06 | 3.88 |   2.34 | 2.154 |    57 |
| 4   | Off  | 399.15 | 2.27 / 2.83 / 4.20 / 24.60 | 3.25 |   2.42 | 2.371 |    57 |

The allocation windows for these groups fell during world startup. JFR sampled chunk reads, ScalableLux light
data and VMP tracking structures in those windows. The samples do not account for all retained bytes

The 38.06 ms tick in the third run had no recorded GC pause, server-thread wait, compilation or execution
sample. Concurrent marking overlapped the tick. Its neighbours were both below 3 ms. The cause remains open

### Age limit with Takt held constant

We compared the two age limits directly with Takt enabled in all four runs. Harvests and placements were
240 per run. Both orders gave similar TPS. The lower limit raised peak time in the first pair and lowered
it in the second. It also raised allocation in both pairs

| Run | Age limit |    TPS | p50 / p95 / p99 / max (ms) |  CPU | Server |    MB | Kills |
| --- | --------: | -----: | -------------------------: | ---: | -----: | ----: | ----: |
| 1   |        15 | 426.03 |  2.13 / 2.71 / 4.01 / 8.92 | 3.32 |   2.29 | 2.176 |    60 |
| 2   |         8 | 420.99 |  2.14 / 2.79 / 3.97 / 9.78 | 3.44 |   2.29 | 2.325 |    47 |
| 3   |         8 | 406.02 | 2.17 / 3.27 / 4.70 / 18.34 | 3.33 |   2.40 | 2.294 |    59 |
| 4   |        15 | 400.80 | 2.21 / 3.20 / 4.47 / 19.16 | 3.72 |   2.42 | 2.150 |    60 |

The third run peaked at 18.34 ms without a GC pause. JFR sampled a scoreboard selector and a light lookup
during a Rascal spawn check. The fourth run peaked at 19.16 ms with a 15.61 ms G1 remark pause

The timing of collections accounts for the higher maxima in the original comparison. The repeat runs give
no consistent benefit from lowering the age limit. We kept the default JVM settings and the Takt patches

## Run the comparison

Follow the [benchmark setup](README.md) with a local pack. Use `--without-takt --variant takt=/bench/takt.jar`
and `--sprint --repeats 2 --jfr`. Run each warm-up length in a separate output directory

The original world has SHA-256 `07e36246e9b76232ca77dc834292dfbca951779dacd69a2a14d613bdf4779ac3`. The world and
custom JARs are local. Record your own fixture hash and mod versions when comparing builds
