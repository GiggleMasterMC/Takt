<p align="center">
    <img src="src/main/resources/assets/takt/icon.png" width="112" height="112" alt="Takt logo, a turquoise T with a mint pulse">
</p>

<h1 align="center">Takt</h1>

<p align="center"><strong>Less overhead. More consistent performance</strong></p>

Takt is a performance and reliability mod for Minecraft on Fabric. The current
build runs on dedicated Minecraft 26.3 servers. Client optimizations are planned

## Features

- Spreads periodic player saves across ticks. Takt flushes player data before
  replacing the previous save and retries failed early writes at the deadline
- Skips redundant biome and structure lookups during mob spawning
- Cuts allocations when entities check which blocks they touch
- Shows enabled patches, autosave timings and available Spark stats in `/takt status`
- Measures tick latency, allocation and GC activity on demand with `/takt sample`
- Lets add-ons register commands and diagnostics through the Takt extension API
- Gives each patch and integration a config switch. Gradle picks up new mixins during the build

## Design principles

Keep gameplay vanilla and saves safe. Profile the work first, then measure what
the patch actually saves. Test it with the other mods people run on their servers

The [performance ideas](docs/performance-ideas.md) list what to measure next.
That can grow to include rendering, networking, memory use, disk I/O and how
mods interact

## Build and install

```sh
./gradlew build
```

Use JDK 25. Copy `build/libs/takt-<version>.jar` to the Fabric server's `mods`
directory. If you're upgrading, replace the old Takt JAR

## Documentation

[Documentation index](docs/README.md) · [Contributing](CONTRIBUTING.md) · [Security policy](SECURITY.md)
