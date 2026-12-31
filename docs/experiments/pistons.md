# Piston movement

[Experiments](../README.md#experiments) | [Block contacts](collisions.md)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

With stacked primed TNT, `moveCollidedEntities` and its callees appeared in 54.3% of server thread samples
in a 30-second Spark profile. Smaller farms may differ

## Piston sweep geometry

Takt uses Minecraft's loop over the piston head's plate and rod. Either can deliver the full push, so
Lithium's single-cuboid shortcut doesn't apply

### Small farm pushes

Counts exclude the search box on both half steps of each eastward push

| Moved block | Targets    | Part sweeps | Distinct boxes |
| ----------- | ---------- | ----------: | -------------: |
| Head        | 1 drop     |           1 |              1 |
| Head        | 8 drops    |          14 |              2 |
| Head        | 4 chickens |           7 |              2 |
| Stone       | 8 drops    |           8 |              1 |
| Slime       | 8 drops    |           8 |              1 |
| Honey       | 8 drops    |           8 |              1 |

The eight-drop replay measured median ns per head step including shape splitting but excluding search and movement

| Lithium | Half step | Original | Reuse first sweep | Original B/step |
| ------- | --------: | -------: | ----------------: | --------------: |
| Off     |         1 |      243 |               265 |             232 |
| Off     |         2 |      421 |               464 |             232 |
| On      |         1 |      297 |               350 |             304 |
| On      |         2 |      370 |               427 |             304 |

Reusing the first sweep slowed all four cases without saving memory. A callback can finish the piston between
drops, so reuse also needs a progress check

### Stacked TNT

A piston pushed 3,000 TNT east over obsidian for two ticks. The prototype prepared both swept boxes once per
tick unless a callback changed the piston. Counts exclude the search box. Only runs with Lithium measured time

| Path | Part sweeps | Prepared | Fresh JVM ms | Prepared ms |
| ---- | ----------: | -------: | -----------: | ----------: |
| Free |      10,500 |        4 |         6.50 |        8.05 |
| Stop |       9,000 |        4 |         6.55 |        7.69 |

Preparing boxes slowed both paths. HotSpot C2 already eliminated the temporary boxes in Minecraft's loop

The geometry replay measured median µs per 3,000 targets

| Loop                | Tick 1 | Tick 2 |
| ------------------- | -----: | -----: |
| Minecraft           |  29.84 |  45.52 |
| Prepared boxes      |  29.37 |  44.56 |
| Without state guard |  29.97 |  44.17 |
| Extending east only |  16.69 |  20.15 |

Even the specialized loop saved under 0.04 ms per push. Moving the targets took most of the time

## Empty piston searches

The guard skipped a search only if every section in reach was absent or empty and the level had no dragon parts.
Times compare median ns per query without and with the guard across 128 calls per layout

| Layout                      | Empty | Skipped | Without Lithium |  With Lithium |
| --------------------------- | ----: | ------: | --------------: | ------------: |
| Clear sections              |   128 |     128 |     16.4 / 14.5 |   26.2 / 19.8 |
| One drop at the chunk edge  |   126 |      62 |     38.1 / 42.4 |   32.0 / 39.5 |
| Four drops outside the grid |   128 |       0 |     58.0 / 73.5 |   50.0 / 63.6 |
| One drop per head           |     0 |       0 |   199.5 / 204.0 | 134.0 / 147.9 |

One nearby drop made the extra check cost more than it saved, so Takt uses Minecraft's search

## Block contacts

Takt checks stationary targets because they can still touch the piston or fire. On short single-axis moves,
it visits the endpoint directly when the swept corner stays in its cell. If only the adjacent cell can be new,
Takt visits it at step 1 and falls back to a sweep near uncertain edges

Direct visits cut allocation in both pairs with fire. The JVM was still warming up and the control also sped up,
so the short runs couldn't establish an overall time saving

### Horizontal contact layers

On short horizontal pushes, Takt visits the adjacent column directly if clipping preserves the contact layers.
Medians per move cover contact traversal only

| Contact replay | Before ns | After ns | Before B | After B |
| -------------- | --------: | -------: | -------: | ------: |
| Takt           |     123.4 |     93.0 |    237.6 |    94.5 |
| With Lithium   |      96.6 |     61.1 |    237.6 |    94.5 |

The shortcut worked for all 384 moves with drops, primed TNT and zombies. Uncertain edges still need a sweep
because clipping can shift the opposite face into another row

## Ground reads

Airborne TNT skips the ground lookup on clear horizontal pushes, saving 24 bytes per lookup. It still reads
the speed factor and checks the ground on collision or landing

Each pair compares normal and skipped ground reads for 1,500 drops pushed over soul sand

| Free push (ns/move) | Without Lithium | With Lithium |
| ------------------- | --------------: | -----------: |
| Original hook       |   1,225 / 1,301 |    599 / 507 |
| Direct arguments    |       900 / 968 |    402 / 408 |

Item subclasses can use the ground state even on a free push. The initial gain with Lithium disappeared in
the second setup, so Takt still reads the ground for drops

## Sticky piston retraction

On retraction, Minecraft looks up the piston base's unit box for each target. The replay measured median µs
per `moveCollidedEntities` call with eight drops

| Lithium | Half step | Original | Unit box | Bytes saved |
| ------- | --------: | -------: | -------: | ----------: |
| Off     |         1 |    24.91 |    22.63 |       1,280 |
| Off     |         2 |    33.65 |    31.23 |       1,280 |
| On      |         1 |    15.76 |    15.80 |           0 |
| On      |         2 |    30.75 |    28.37 |           0 |

Takt reuses the immutable box, which saved allocation without Lithium. Batch times overlapped in all four
pairs, so the replay couldn't establish a throughput gain

## Slime launches

A slime block can launch a drop even if the swept face misses it. Takt leaves the launch order intact and
extends the TNT collision shortcuts to ordinary drops. Times cover `moveCollidedEntities` in µs for the
second half step of an eastward push

| Lithium | Drops | Free before / after | Wall before / after | B saved per drop (free / wall) |
| ------- | ----: | ------------------: | ------------------: | -----------------------------: |
| Off     |     8 |       14.49 / 13.37 |       15.00 / 17.27 |                        48 / 48 |
| Off     |   128 |     314.83 / 183.09 |     336.59 / 206.61 |                        48 / 48 |
| On      |     8 |       15.39 / 11.97 |         9.26 / 7.58 |                      168 / 112 |
| On      |   128 |     132.14 / 115.81 |     126.90 / 126.43 |                      168 / 112 |

Both shortcuts saved memory. The eight-drop wall slowdown without Lithium reversed in a short repeat, so
the effect on small pushes remains unclear

## Honey blocks

Horizontal honey pushes search for targets in front and then for riders on top. A callback can add a rider
between searches. The prototype checked both regions first and skipped both calls on an empty box

Times show median ns per eastward half step

| Drops        | Without Lithium, before / after | With Lithium, before / after |
| ------------ | ------------------------------: | ---------------------------: |
| None         |                        200 / 56 |                     110 / 58 |
| One airborne |                       163 / 218 |                    190 / 289 |
| One riding   |                     2480 / 2553 |                  1920 / 2017 |
| Eight riding |                   18957 / 15825 |                11639 / 12850 |

An occupied box required three searches and added 256 B per step without Lithium or 232 B with it. Takt uses
the two original searches. Reusing the surface box saved nothing over Minecraft's implementation

## Connected blocks

Takt skips the second read of each air block beside slime or honey. Pairs compare median ns per eastward
resolution without and with this check. Skips count avoided reads

| Layout         | Skips | Without Lithium | With Lithium |
| -------------- | ----: | --------------: | -----------: |
| Stone          |     0 |       157 / 168 |    114 / 108 |
| Slime          |     4 |       435 / 296 |    212 / 181 |
| Slime, no air  |     0 |       562 / 532 |    293 / 295 |
| 12 honey, line |    48 |     2702 / 1944 |  2886 / 2108 |
| 4 x 3 slime    |    32 |     4651 / 2929 |  2186 / 1751 |

Exposed slime and honey took less time to resolve. Stone never reaches the check, so its timings illustrate
how much short runs can vary

## Branch center reads

Takt passes the center block's state from the sticky test to the branch check. Pairs compare reads and
median ns per resolution before and after reuse. Read counts come from runs with Lithium

| Layout            |    Reads | Without Lithium | With Lithium |
| ----------------- | -------: | --------------: | -----------: |
| Stone             |    4 / 4 |       108 / 105 |      84 / 79 |
| Slime             |   10 / 9 |       240 / 214 |    155 / 147 |
| 12 honey, line    |  87 / 75 |     1750 / 1608 |  1213 / 1116 |
| 4 x 3 slime       | 105 / 93 |     2304 / 2217 |  1712 / 1641 |
| Intersecting rows |  62 / 56 |     1448 / 1381 |  1124 / 1081 |

Capturing the state directly avoided the extra 96 B that wrapping the sticky test cost on intersecting rows

## Sustained farm load

All farm tables report CPU (µs) and allocated bytes per server tick.
The [piston farm](../benchmarks/README.md#piston-farm) moved 16 rows of 11 blocks with `mixin.pistonmovement`
off (A) or on (B). In the first table, Resolve and Move overlap. Both totals and tick times use ms

| Lithium | Run | Resolve |   Move |  TPS | CPU |   Bytes |   p95 |   p99 |    Max |
| ------- | --- | ------: | -----: | ---: | --: | ------: | ----: | ----: | -----: |
| On      | A1  |   19.86 |  99.13 | 2574 | 254 | 176,912 | 0.955 | 1.295 |  7.894 |
| On      | B1  |   24.55 | 157.16 | 1629 | 475 | 180,906 | 1.256 | 2.150 | 62.994 |
| On      | B2  |   17.07 |  69.32 | 2700 | 299 | 212,898 | 0.751 | 0.896 | 42.742 |
| On      | A2  |   17.83 |  67.21 | 2497 | 345 | 182,436 | 0.792 | 0.931 |  7.429 |
| Off     | A1  |   24.56 | 107.65 | 2779 | 293 | 182,099 | 0.816 | 1.140 | 30.206 |
| Off     | B1  |   18.83 | 104.12 | 2856 | 293 | 187,151 | 0.816 | 1.025 | 28.881 |
| Off     | B2  |   18.80 |  71.76 | 2712 | 293 | 190,690 | 0.804 | 0.941 | 29.608 |
| Off     | A2  |   23.16 |  74.94 | 2825 | 299 | 195,105 | 0.837 | 0.943 | 14.901 |

Without Lithium, resolution ran 19% to 23% faster but full moves gained only 3% to 4%. With Lithium, the
faster resolver depended on launch order. This test toggled the entire feature and couldn't isolate the
cause of either spike on pull ticks

### Resolver only

Only A omitted `PistonStructureResolverMixin` from the full pack with Lithium. Pull and Resolve show
medians over 120 pull ticks. GC shows pause time during the worst tick

| Run | CPU µs |   Bytes | Pull ms | Resolve µs | p99 ms | Max ms | GC ms |
| --- | -----: | ------: | ------: | ---------: | -----: | -----: | ----: |
| A1  |    378 | 179,015 |   1.047 |       41.9 |  1.198 |  49.72 | 39.92 |
| B1  |    384 | 183,607 |   0.942 |       34.5 |  1.107 |  51.40 | 43.44 |
| B2  |    391 | 183,655 |   0.993 |       37.8 |  1.304 |   1.91 |  0.00 |
| A2  |    306 | 172,364 |   0.818 |       39.9 |  1.195 |  48.95 | 47.72 |

The resolver ran faster in both pairs, but CPU rose and whole pull times varied by launch order.
JFR sampled Lithium's border listener registration on three slow ticks outside GC but couldn't establish
how long it took

### Pending extensions

B skips duplicate events and extensions blocked by moving pistons before resolution.
Successful extensions cost one extra read. The [farm](../benchmarks/README.md#piston-farm) medians
cover resolution and the whole push tick

| Run | Resolve µs | Push ms | CPU µs |   Bytes |   TPS | p99 ms | Max ms |
| --- | ---------: | ------: | -----: | ------: | ----: | -----: | -----: |
| A1  |     108.30 |  0.7188 |    313 | 176,688 | 2,666 |  0.971 |  30.97 |
| B1  |      70.05 |  0.6816 |    332 | 175,751 | 2,554 |  0.888 |  43.52 |
| B2  |      74.90 |  0.6852 |    345 | 177,435 | 2,614 |  0.898 |   1.51 |
| A2  |     101.10 |  0.7666 |    358 | 184,187 | 2,478 |  0.973 |   1.34 |

The checks cut resolutions per extension from 79 to 32. Median push ticks fell 5.2% and 10.6%, but CPU and
TPS varied by launch order and both B maxima rose

### Isolated pistons

Only B checks the front block before pushing. For 120 extensions, [`piston-single`](../benchmarks/README.md#piston-farm)
reports median time in `checkIfExtend` across 16 isolated sticky pistons and median whole-tick time

| Run | Check µs | Push µs | CPU µs |   Bytes |   TPS | p99 ms | Max ms |
| --- | -------: | ------: | -----: | ------: | ----: | -----: | -----: |
| A1  |    42.90 |  499.60 |    280 | 102,419 | 2,763 |  0.805 |  67.15 |
| B1  |    37.70 |  444.55 |    247 | 104,291 | 3,379 |  0.608 |   1.26 |
| B2  |    40.85 |  460.10 |    241 | 102,726 | 3,273 |  0.666 |   1.05 |
| A2  |    17.45 |  400.80 |    228 | 100,876 | 3,639 |  0.565 |   1.74 |

The front read skipped 3,840 failed resolutions but showed no consistent time saving. Takt uses the check for the
[farm result](#pending-extensions)

### Moving piston border listeners

On the [farm](../benchmarks/README.md#piston-farm), B bypasses Lithium's border cache only for exact
`PistonMovingBlockEntity` instances. Lithium still checks the live border and chunk readiness

| Run | Listeners | CPU µs |   Bytes |   TPS | p99 ms | Max ms | GC overlap ms |
| --- | --------: | -----: | ------: | ----: | -----: | -----: | ------------: |
| A1  |    46,080 |    339 | 185,607 | 2,407 |  0.994 |  51.16 |         50.27 |
| B1  |         0 |    365 | 183,832 | 2,376 |  0.988 |  29.97 |         28.66 |
| B2  |         0 |    345 | 180,825 | 2,410 |  1.036 |  32.33 |         30.63 |
| A2  |    46,080 |    397 | 185,376 | 2,183 |  1.029 |  41.60 |         40.25 |

Eliminating listener registrations cut allocation in both pairs. CPU, TPS and p99 varied by launch order.
Each maximum overlapped GC

## Lithium collision lists

For ordinary TNT and drops moving horizontally on one axis without stepping up, Takt passes Lithium's sweeper
directly to `Shapes.collide`. With 3,000 TNT, median allocation per free push fell from 4.956 to 3.744 MB.
Wall pushes also allocated less but barely ran faster

Without Lithium, Guava's iterator overload raised allocation, so Takt uses Minecraft's block list

## TNT collision queries without Lithium

For TNT and drop collision queries, Takt skips sections containing only ordinary TNT and drops. When these
entities form a majority, Takt checks only potential obstacles in section order. Subclasses remain eligible

Each row adds one filter to a different baseline. Times show median ms per two-tick push of 3,000 TNT

| Stack    | Change                       |    Free lookup |    Wall lookup |
| -------- | ---------------------------- | -------------: | -------------: |
| TNT only | Skip section                 | 213.21 to 0.31 | 227.21 to 0.34 |
| One drop | Filter TNT in mixed sections | 225.92 to 0.40 | 207.96 to 0.42 |
| 64 drops | Skip ordinary items too      |   2.92 to 0.30 |   2.35 to 0.32 |

A single drop triggered 17,994,000 TNT pair checks without the mixed filter. Including drops in the
filter also avoided rebuilding the list when they left and returned. Signed zero in the initial vertical
speed explained the cold TNT-only hash difference
