# Takt architecture

Parent: [Documentation index](README.md)

## Contents

- [Takt architecture](#takt-architecture)
  - [Contents](#contents)
  - [Feature ownership](#feature-ownership)
  - [Build and startup](#build-and-startup)
  - [Extension commands](#extension-commands)
  - [Diagnostics](#diagnostics)

## Feature ownership

Takt currently runs on dedicated Fabric servers. Group Vanilla mixins by feature in `mixins`. Put any state or status provider in the matching package outside `mixins`. For an optional mod, put its adapter and mixins in `integrations.<mod>`

| Feature | Behavior |
| --- | --- |
| Autosave | Spreads periodic player saves across ticks and flushes player NBT before replacing the previous file. If an early save fails, Takt retries it at the deadline. Manual saves, logout and shutdown write current player data |
| Natural spawning | Skips a biome lookup outside the water ambient category and reuses structure references from chunks that are already ticking entities. Vanilla still applies spawn rules and mob caps and picks what spawns |
| Block contacts | Walks stationary boxes and both endpoints of a moving box directly. Vanilla handles the sweep between the endpoints. Block order and early exit stay the same |

Keep live world state on the thread that owns it. When a measured hot path has work that can run independently, give a bounded worker queue inputs it owns. Apply results on the owning thread in the order the game requires. Include input preparation, queue delay and applying the result in the comparison

## Build and startup

Add `@MixinOption` to `mixins.<feature>.package-info.java` for a Vanilla patch. For a mod integration, put `@Integration` on `integrations.<mod>.package-info.java` and its mixins in `integrations.<mod>.mixins`

Built-in status extensions implement `TaktExtension` directly and need a public no-argument constructor. Other mods can add a `takt:extension` entrypoint to their own Fabric metadata

Gradle reads the compiled classes to generate the feature index, Fabric entrypoints and Mixin configurations. Takt reads the defaults and config overrides at startup and checks which target mods are installed. The Mixin plugin and extension loader use the same result. Once loaded, the mixins run directly in the tick paths

On first startup, Takt writes `config/takt.properties` with the defaults commented out. To turn something off, set `mixin.autosave=false` or `integration.spark=false` and restart. That disables the group's mixins and built-in entrypoints together

## Extension commands

Add-ons register commands through `TaktExtension.Registration.command` in their `takt:extension` entrypoint. The factory receives Minecraft's `CommandBuildContext` when the dispatcher is built. Return a Brigadier literal builder as you would for a Fabric command

```java
registration.command(context -> Commands.literal("hello")
        .executes(command -> {
            command.getSource().sendSuccess(() -> Component.literal("Hello from the add-on"), false);
            return 1;
        }));
```

An add-on with mod ID `example_addon` exposes that command under `/takt extensions example_addon hello`. The `/takt` operator permission applies to the whole tree. Mod IDs come from Fabric metadata and duplicate names within a namespace keep the first registration. `status` and `sampleContext` can add lines to `/takt status` and `/takt sample status` respectively

## Diagnostics

Run `/takt status` to see which groups are active. With autosave enabled, it shows early save attempts and timings, plus the time spent on the last and slowest periodic save. At the deadline, it breaks out player NBT, chunk-save calls and other work on the server thread

These are periodic save timings on the server thread. Async I/O, manual saves and shutdown are outside that measurement. If Spark provides tick stats, the same command shows them too

Start a bounded sample with `/takt sample start 1200`. `/takt sample status` shows progress and the last result. `/takt sample stop` finishes a running sample at the next completed tick or cancels an empty one. The report includes tick latency, allocation on the server thread, process CPU time and JVM GC counters when available

Use `/takt sample start 1200 templates` to also record structure template loads. `/takt sample status` gives the totals and `/takt sample templates [page]` lists the last completed sample by template ID. The sampler counts successful loads and failed or missing loads on cache misses, including loads on worldgen threads. It counts a completed DataFixer conversion when the decoded template has an older data version. A cached template lookup does no counting work

Resource reloads and explicit cache removals have their own counters. Treat repeated loads across either of those events separately from repeats during ordinary play. Template loads still in progress at the end of the window are excluded. The summary keeps counting after the first 4,096 distinct IDs and shows how many attempts were omitted from the per-ID report

When Spark is enabled, sample status can also show Spark's rolling TPS and MSPT, labeled with those windows. The native sample still covers the requested interval. Use Spark's profiler directly for stack traces [Spark profiler guide](https://spark.lucko.me/docs/guides/Finding-lag-spikes)
