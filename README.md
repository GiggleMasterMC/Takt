<p align="center">
    <img src="src/main/resources/assets/takt/icon.png" width="112" height="112" alt="Takt logo">
</p>

<h1 align="center">Takt</h1>

**Takt is a performance mod for dedicated Minecraft servers running Fabric**

Takt reduces work during mob spawning, player saves, entity movement and structure loading

[Download Takt](https://github.com/GiggleMasterMC/Takt/releases/latest) ·
[Server guide](docs/server.md) · [Features](docs/features.md) · [Benchmarks](docs/benchmarks/README.md)

## Install

1. Check the [server requirements](docs/server.md#install) and download the JAR from the latest release
2. Put the JAR in `mods/` and restart the server. Replace the old JAR when upgrading
3. Run `/takt status` as an operator

Players can join without installing Takt

## Benchmarks

### Full modpack

Five Carpet players ran with [152 mod JARs](docs/benchmarks/mod-versions.md#full-pack).
Each JVM ran 7,200 warm-up and 2,400 uncapped ticks. The second pair reversed the order

| Pair | Takt |    TPS | p99 (ms) | Max (ms) | CPU (ms/tick) |
| ---- | ---- | -----: | -------: | -------: | ------------: |
| 1    | Off  | 386.75 |     4.32 |    21.66 |          3.96 |
| 1    | On   | 415.73 |     4.13 |    24.86 |          3.07 |
| 2    | On   | 423.76 |     4.14 |    19.67 |          3.48 |
| 2    | Off  | 390.42 |     4.35 |    13.90 |          3.61 |

Throughput rose **7.5% and 8.5%**. The longest tick grew in both pairs.
All four peaks [overlapped GC](docs/benchmarks/full-pack.md#worst-tick-follow-up)

### Piglin Donjon

The [structure index test](docs/benchmarks/piglin-donjon.md) checked monster spawns at 2,500 positions
in a Dungeons and Taverns dungeon with 14,867 pieces

| Search     | Uncapped TPS | Time per query |
| ---------- | -----------: | -------------: |
| Linear     |         39.4 |        65.7 µs |
| Takt index |    **534.8** |    **0.39 µs** |

The [server mod test plan](docs/benchmarks/server-mods.md) covers capped and uncapped runs with and without Lithium,
C2ME, FerriteCore, ModernFix and VMP

## What Takt optimizes

- **Spawning** skips the biome lookup for most mob categories and indexes large jigsaw structures
- **Player saves** spread across ticks. Takt flushes each file before replacing the previous save
- **Entity movement** starts with a smaller buffer. Short moves can skip intermediate block checks
- **Portals** reuse the current chunk when checking sites
- **Structure loading** uses verified dimensions to skip decoding entire templates

See the [feature list](docs/features.md) for defaults and optional integrations

## Configuration

Run `/takt sample start 1200` to measure 1,200 ticks and `/takt sample status` to read the result. The
[server guide](docs/server.md) covers config changes, diagnostics and the optional farm rule

## Build from source

Use the [required JDK](docs/development.md). Run `./gradlew build` on Linux or macOS and `.\gradlew.bat build`
on Windows. The server JAR is `build/libs/takt-<version>.jar`

[Development](docs/development.md) · [Contributing](CONTRIBUTING.md) · [Benchmarks](docs/benchmarks/README.md) ·
[Documentation](docs/README.md) · [Security](SECURITY.md)
