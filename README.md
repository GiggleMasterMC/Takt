<p align="center">
    <img src="src/main/resources/assets/takt/icon.png" width="112" height="112" alt="Takt logo">
</p>

<h1 align="center">Takt</h1>

**Takt is a performance mod for dedicated Minecraft servers running [Fabric](https://fabricmc.net/)**

Takt reduces tick time by skipping redundant checks during mob spawning, reusing collision data and spreading
player saves across ticks. Players can join without installing Takt

[Download](https://github.com/GiggleMasterMC/Takt/releases/latest) | [Documentation](docs/README.md) |
[Benchmarks](docs/benchmarks/README.md) | [Configuration](docs/server.md) | [Contributing](CONTRIBUTING.md)

## What Takt optimizes

| Area             | Optimization                                                                      |
| ---------------- | --------------------------------------------------------------------------------- |
| Mob spawning     | Skips redundant biome lookups and indexes large structures by chunk               |
| TNT              | Skips sight rays through clear air and shares equal velocities across stacked TNT |
| Entities         | Reuses tracking data while an entity stays in the same section                    |
| Pistons          | Reuses collision bounds and skips redundant extension checks                      |
| World generation | Reads structure bounds and connectors without decoding every block                |
| Inventories      | Reuses the listener index when Minecraft registers the same listener again        |
| Player saves     | Spreads saves across ticks and flushes each file before replacing the old save    |
| Portals          | Reuses the current chunk when checking portal sites                               |

Check the [feature list](docs/features.md) for individual switches and defaults

## Compatibility

Takt detects optional mods at startup. Run `/takt status` to check which integrations loaded

| Mod                            | Integration                                                                        |
| ------------------------------ | ---------------------------------------------------------------------------------- |
| [Lithium][lithium]             | Uses section counts for collisions and lets Lithium trace TNT rays through terrain |
| [Very Many Players][vmp] (VMP) | Skips repeated player scans when tracking data stays valid                         |
| [Carpet][carpet]               | Sets up the network context for fake players                                       |
| [spark][spark]                 | Shows rolling TPS and MSPT in `/takt sample status`                                |

[lithium]: https://modrinth.com/mod/lithium
[vmp]: https://modrinth.com/mod/vmp-fabric
[carpet]: https://modrinth.com/mod/carpet
[spark]: https://modrinth.com/mod/spark

Run the [same benchmark](docs/benchmarks/server-mods.md) with and without [C2ME](https://modrinth.com/mod/c2me-fabric),
[FerriteCore](https://modrinth.com/mod/ferrite-core) and [ModernFix](https://modrinth.com/mod/modernfix)

## Performance

### Large structures

The [Piglin Donjon benchmark](docs/benchmarks/piglin-donjon.md) compared two ways to check mob spawns in a
[Dungeons and Taverns](https://modrinth.com/datapack/dungeons-and-taverns) structure with 14,867 pieces.
Minecraft searched the piece list. Takt checked only pieces that intersected the spawn chunk

| Search     | Uncapped TPS | Time per query |
| ---------- | -----------: | -------------: |
| Linear     |         39.4 |        65.7 µs |
| Takt index |    **534.8** |    **0.39 µs** |

### Modded survival

Five [Carpet][carpet] players walked routes, fought husks, harvested wheat and placed blocks on a server with
[152 mod JARs](docs/benchmarks/mod-versions.md#full-pack). Each JVM ran 7,200 warm-up ticks and 2,400 uncapped
measurement ticks. The second pair reversed the order

| Pair | Takt |    TPS | p99 (ms) | Max (ms) | CPU (ms/tick) | Kills |
| ---- | ---- | -----: | -------: | -------: | ------------: | ----: |
| 1    | Off  | 386.75 |     4.32 |    21.66 |          3.96 |    60 |
| 1    | On   | 415.73 |     4.13 |    24.86 |          3.07 |    56 |
| 2    | On   | 423.76 |     4.14 |    19.67 |          3.48 |    60 |
| 2    | Off  | 390.42 |     4.35 |    13.90 |          3.61 |    59 |

Throughput rose **7.5%** in the first pair and **8.5%** in the second. Kill counts varied.
Both pairs had a lower p99 and a longer worst tick with Takt. All four peaks
[overlapped garbage collection](docs/benchmarks/full-pack.md#worst-tick-follow-up)

### TNT explosions

The [TNT tests](docs/experiments/explosions.md) measured visibility checks and knockback in waves of 13 TNT
and bursts of 10,000 TNT in one tick. The visibility scan reduced allocations in large bursts but
[raised CPU time in both small-wave comparisons](docs/experiments/explosions.md#final-visibility-toggle)

## Installation

1. Check the [server requirements](docs/server.md#install) and download the
   [latest release](https://github.com/GiggleMasterMC/Takt/releases/latest)
2. Put the JAR in `mods/`. Replace the previous JAR when upgrading
3. Restart the server and run `/takt status` as an operator

## Configuration

Edit `config/takt.properties` after the first startup. Run `/takt config check` to preview changes.
Restart the server to apply them

Measure 1,200 ticks with `/takt sample start 1200`. Read the results with `/takt sample status`

[Tick diagnostics](docs/server.md#measure-tick-time) | [Optional farm rule](docs/server.md#farm-stations)

## Development

Trace the Minecraft code and check installed mods before changing a tick path. Test the shortcut and its
fallback against the original behavior. Compare both run orders and verify equal work before reporting timings

Build with JDK 25. Run `./gradlew build` on Linux or macOS and `.\gradlew.bat build` on Windows.
The server JAR is `build/libs/takt-<version>.jar`

[Development guide](docs/development.md) | [Contributing](CONTRIBUTING.md) | [Security](SECURITY.md)

## Special thanks

Special thanks to [Incendium](https://modrinth.com/datapack/incendium) for exposing so many performance
bottlenecks in Minecraft that maintaining a performance mod eventually seemed like the easier option

We just wanted a nicer Nether man...
