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

## Run the comparison

Follow the [benchmark setup](README.md) with a local pack. Use `--without-takt --variant takt=/bench/takt.jar`
and `--sprint --repeats 2 --jfr`. Run each warm-up length in a separate output directory

The original world has SHA-256 `07e36246e9b76232ca77dc834292dfbca951779dacd69a2a14d613bdf4779ac3`. The world and
custom JARs are local. Record your own fixture hash and mod versions when comparing builds
