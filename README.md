<p align="center">
    <img src="src/main/resources/assets/takt/icon.png" width="112" height="112" alt="Takt logo">
</p>

<h1 align="center">Takt</h1>

**Takt is a performance mod for dedicated Minecraft servers running Fabric**

A single dungeon can contain thousands of structure pieces. When Minecraft checks where a monster can spawn, Takt
narrows the search to pieces that intersect the current chunk. It also spreads player saves across ticks and skips
work during entity movement and portal creation

[Download Takt](https://github.com/GiggleMasterMC/Takt/releases/latest) ·
[Server guide](docs/server.md) · [Features](docs/features.md) · [Benchmarks](docs/benchmarks/README.md)

## Install

1. Check the [server requirements](docs/server.md#install) and download the JAR from the latest release
2. Put the JAR in `mods/` and restart the server. Replace the old JAR when upgrading
3. Run `/takt status` as an operator. Performance patches default to on. Gameplay rules are opt-in

Players can join without installing Takt

## Benchmarks

| Workload                                          | Metric               |  Before |       After |
| ------------------------------------------------- | -------------------- | ------: | ----------: |
| Five Carpet players, full pack                    | p99 tick time        | 4.56 ms | **4.02 ms** |
| Five Carpet players, full pack                    | Process CPU per tick | 3.80 ms | **3.13 ms** |
| [Piglin Donjon](docs/benchmarks/piglin-donjon.md) | Uncapped TPS         |    39.4 |   **534.8** |

The [full-pack benchmark](docs/benchmarks/full-pack.md) compared 152 mod JARs with and without Takt. After 7,200
warm-up ticks, p99 fell in both runs and the longest tick grew in both. With 1,200 warm-up ticks, p99 rose from
5.49 to 5.70 ms

The Donjon test isolated the structure index in a Dungeons and Taverns dungeon with 14,867 pieces. The index and
linear search agreed on piece hits and monster spawn lists at all 2,500 test positions

The [server mod test plan](docs/benchmarks/server-mods.md) covers capped and uncapped runs with and without Lithium,
C2ME, FerriteCore, ModernFix and VMP

## What Takt optimizes

- **Spawning** skips the biome lookup for most mob categories and indexes large jigsaw structures
- **Player saves** spread across ticks. Takt flushes the new file before replacing the previous save
- **Entity movement** starts with a smaller buffer. Short moves can skip intermediate block checks
- **Portals** reuse the current chunk while checking potential portal sites
- **Structure loading** uses verified template dimensions to avoid decoding a full template just to get its size

See the [feature list](docs/features.md) for defaults and optional integrations

## Configuration

Run `/takt sample start 1200` to measure 1,200 ticks and `/takt sample status` to read the result. The
[server guide](docs/server.md) covers config changes, diagnostics and the optional farm rule

## Build from source

Use the [required JDK](docs/development.md). Run `./gradlew build` on Linux or macOS and `.\gradlew.bat build`
on Windows. The server JAR is `build/libs/takt-<version>.jar`

[Development](docs/development.md) · [Contributing](CONTRIBUTING.md) · [Benchmarks](docs/benchmarks/README.md) ·
[Documentation](docs/README.md) · [Security](SECURITY.md)
