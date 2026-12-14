# Takt

**Server performance & reliability**

A server-side Fabric mod focused on consistent tick times, efficient resource
usage and reliable data persistence while preserving vanilla gameplay.

Takt supports Minecraft 26.3. It spreads periodic player saves across ticks and
flushes player NBT to disk before Minecraft rotates the backup.
If an early NBT save fails, the player is retried at the autosave deadline.
Manual saves and shutdown still save every player.

Natural spawning skips an unused biome lookup outside the water ambient
category and reads structure references directly from server chunks that are
already ticking entities. Other chunks still use Minecraft's normal lookup.
Spawn rules, mob caps and random selection are handled by Vanilla.

Stationary block-contact checks skip the temporary iterator while preserving
Minecraft's block order and early exit. Moving entities use the swept path.

## Diagnostics

Operators can run `/takt status` to see completed autosaves and player save
attempts since startup. The last autosave and the slowest deadline show elapsed
server-thread time for player NBT, chunk saves, and other work such as player
statistics, advancements, and world data. Early player saves and their NBT time
appear separately. The timing excludes work done later by asynchronous I/O
workers and excludes manual saves and shutdown. When Spark is installed, the
same command shows recent TPS and the mean and 95th-percentile tick time.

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

Java source uses the Android variant of Google Java Style with four-space indentation.
Run `./gradlew spotlessApply` to format it.
The build checks formatting with Spotless.

Install `build/libs/takt-<version>.jar` in the server's `mods` directory. When
upgrading from an earlier build, replace the previous JAR. Clients can connect
without Takt.

Use `./gradlew testProbeJar` to build the separate verification mod for the
local smoke script in `src/test/server_smoke.py`.
