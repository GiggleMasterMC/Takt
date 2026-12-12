# Takt

A server-side Fabric mod for Minecraft 26.3. It spreads periodic player saves
across ticks and flushes player NBT to disk before Minecraft rotates the backup.
Manual saves and shutdown still save every player.

Natural spawning skips an unused biome lookup outside the water ambient
category. Spawn rules, mob caps and random selection are handled by Vanilla.

## Diagnostics

Operators can run `/takt status` to see periodic autosave cycles and player
save attempts since startup. When Spark is installed, the same command shows
recent TPS and the mean and 95th-percentile tick time from its public API.

Takt discovers its built-in extensions at build time. An extension directly
implements `TaktExtension` and has a public class and a public no-argument
constructor. Other server-side mods can use the same interface by declaring
their `takt:extension` entrypoint in their own Fabric metadata. Status providers
receive the requesting Minecraft server and run on its main thread.

Mixins targeting Minecraft live in `mixins`. The build adds classes annotated
with `@Mixin` in that package to the Vanilla mixin configuration. An integration
that needs to patch another mod owns its mixins under `integrations.<mod>.mixins`
and uses a dedicated mixin configuration for that package.

## Build

Use JDK 25 and the Gradle wrapper. Fabric Loom resolves Minecraft, Loader and
the API dependencies.

```sh
./gradlew build
```

Install `build/libs/takt-<version>.jar` in the server's `mods` directory. When
upgrading from an earlier build, replace the previous JAR. Clients can connect
without Takt.

Use `./gradlew testProbeJar` to build the separate verification mod for the
local smoke script in `src/test/server_smoke.py`.
