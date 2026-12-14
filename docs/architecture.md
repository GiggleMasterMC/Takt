# Takt architecture

Parent: [Documentation index](README.md)

## Contents

- [Takt architecture](#takt-architecture)
  - [Contents](#contents)
  - [Feature ownership](#feature-ownership)
  - [Build and startup](#build-and-startup)
  - [Diagnostics](#diagnostics)

## Feature ownership

Takt currently runs on dedicated Fabric servers. Group Vanilla mixins by feature in `mixins`. Put any state or status provider in the matching package outside `mixins`. For an optional mod, put its adapter and mixins in `integrations.<mod>`

| Feature | Behavior |
| --- | --- |
| Autosave | Spreads periodic player saves across ticks and flushes player NBT before replacing the previous file. If an early save fails, Takt retries it at the deadline. Manual saves, logout and shutdown write current player data |
| Natural spawning | Skips a biome lookup outside the water ambient category and reuses structure references from chunks that are already ticking entities. Vanilla still applies spawn rules and mob caps and picks what spawns |
| Block contacts | Walks stationary boxes and both endpoints of a moving box directly. Vanilla handles the sweep between the endpoints. Block order and early exit stay the same |

## Build and startup

Add `@MixinOption` to `mixins.<feature>.package-info.java` for a Vanilla patch. For a mod integration, put `@Integration` on `integrations.<mod>.package-info.java` and its mixins in `integrations.<mod>.mixins`

Built-in status extensions implement `TaktExtension` directly and need a public no-argument constructor. Other mods can add a `takt:extension` entrypoint to their own Fabric metadata

Gradle reads the compiled classes to generate the feature index, Fabric entrypoints and Mixin configurations. Takt reads the defaults and config overrides at startup and checks which target mods are installed. The Mixin plugin and extension loader use the same result. Once loaded, the mixins run directly in the tick paths

On first startup, Takt writes `config/takt.properties` with the defaults commented out. To turn something off, set `mixin.autosave=false` or `integration.spark=false` and restart. That disables the group's mixins and built-in entrypoints together

## Diagnostics

Run `/takt status` to see which groups are active. With autosave enabled, it shows early save attempts and timings, plus the time spent on the last and slowest periodic save. At the deadline, it breaks out player NBT, chunk-save calls and other work on the server thread

These are periodic save timings on the server thread. Async I/O, manual saves and shutdown are outside that measurement. If Spark provides tick stats, the same command shows them too
