# Develop Takt

[Documentation index](README.md)

Use JDK 25 and Python 3.11 or newer. For performance changes, follow the [benchmark guide](benchmarks/README.md)

## Run the project checks

Run this command from a Git checkout. CI runs the same check on Linux and Windows

```sh
python scripts/check.py
```

The script checks text files and links, runs the Python tests and builds Takt and both probes.
Gradle also runs GameTests and Spotless. Format Java with

```sh
./gradlew spotlessApply
```

On Windows, use `./gradlew.bat` in PowerShell or Command Prompt. Install `build/libs/takt-<version>.jar` on your server.
Keep `takt-test-probe.jar` and `takt-benchmark-probe.jar` in `build/libs/` for local tests

After changing Gradle tasks, run `python scripts/check_gradle.py` with the dependencies cached locally.
It adds, changes and removes declarations in a temporary project and compares clean and incremental output
byte for byte. It also checks the integration flags and the published feature list

## Run GameTests

`build` runs the server GameTests. To run just those tests, use

```sh
./gradlew runGameTest
```

The default server runs without Lithium or VMP. CI also runs these four combinations on Linux

```sh
./gradlew runGameTest -PtestOptIns
./gradlew runGameTest -PtestOptIns -PwithLithium
./gradlew runGameTest -PtestOptIns -PwithVmp
./gradlew runGameTest -PtestOptIns -PwithLithium -PwithVmp
```

`-PtestOptIns` enables every off-by-default `mixin.*` and the farm rule. Before each run Gradle writes
`takt.properties` and the [test station](../src/gametest/fixtures/nether.properties) under
`build/run/gameTestOptIns/config`. The default server keeps its own config.
Both mod flags also work on the default server and accept `true` or `false`. For a local VMP build, replace
`-PwithVmp` with `-PvmpJar=/path/to/vmp.jar`. Gradle checks the mod ID before launch

The tests check the loaded mods and adapters, then exercise inventory selection, item currents, TNT damage,
visibility, Lithium's air shortcut and section reuse in the active tracker. Put test probes in `gametest.mixins`.
Gradle registers them only in the GameTest mod

Add a public class under `src/gametest/java` with a public no-argument constructor and a public instance method
annotated with `@GameTest`. Gradle scans compiled methods and lists each test class once under `fabric-gametest` in
`build/generated/takt-gametests/fabric.mod.json`. It also registers public test classes that directly implement
`TaktExtension` under `takt:extension`. Both lists use fully qualified class names in alphabetical order

The runner includes `minecraft:always_pass` in the total. For a list of individual results, pass
`-Dfabric-api.gametest.report-file=/absolute/path/to/report.xml` to the test JVM

Use one sequence per scenario. Keep shared setup in fixtures and expected results in the test. Use `thenWaitUntil`
for a condition that may take several ticks. Minecraft can run the next step on the same tick after a failed
`thenExecute` assertion, so check prerequisites before creating objects that later steps need

See [item transport](experiments/item-transport.md#sorter-checks) for the sorter cases. The transport stress test
uses a 64 by 64 block arena with 16 regions, 400 chickens and 64 water channels. Check each hopper's stack size,
the flock count and whether any drops remain

## Run a local server smoke test

Set `JAVA_HOME` to JDK 25 or put it on `PATH`. Use an installed Fabric 26.3 server in `.local/fixtures/vanilla`
with `libraries/`, `versions/26.3/server-26.3.jar` and `eula.txt`. Put Carpet, Fabric API, `takt-<version>.jar` and
`takt-test-probe.jar` in its `mods/` directory

```sh
python -B -m tools.tests .local/fixtures/vanilla --all
python -B -m tools.tests .local/fixtures/vanilla --carpet
python -B -m tools.tests .local/fixtures/vanilla --config
python -B -m tools.tests .local/fixtures/vanilla --staggered
```

The runner checks the fixture once and starts each scenario in a disposable directory under `.local/runs/`.
Only restarts in the same scenario reuse the world. Each start binds to `127.0.0.1` and checks the console for
`BLOCK_TRAVERSAL_PARITY_OK`. Logs stay in `.local/results/tests/<scenario>/` or the directory set with `--output`.
Use `--keep-server` to inspect the working files after a failure

`--carpet` checks four setups. With Carpet and Fabric API present, a fake player and a local network client join
together. The login probe uses Minecraft 26.3 protocol 777. The other runs omit Carpet, omit Fabric API or disable the
integration

`--config` starts with an invalid autosave setting, checks the warning and status, then corrects the value while the
server runs. It verifies the preview, the active state after restart and the exact config bytes across both starts

`--registration` checks feature loading and add-on commands. Use `--with-spark` with Spark installed,
`--without-autosave` to disable the autosave patch or `--without-diagnostics` to check that `/takt sample` is
unavailable. `--all` covers both diagnostics states by default. `--vanilla-periodic` runs the save checks with autosave
disabled

`--force-failure` checks that a failed write leaves the current save and backup byte for byte intact. It checks for
leftover temporary files and reloads the next successful save after restart. `--staggered` fails one early write and
checks that the deadline retry saves the new level, rotates the previous save into the backup and leaves no temp file

Smoke tests and benchmarks use [the same server runner](../tools/server/server.py). It logs console output, sends
`stop` after a successful run and terminates the child process if startup, a test or shutdown times out.
Run `python -B -m unittest discover -s scripts -p test_local_server.py` to exercise these paths without Minecraft

Run `pyright` from the repo root to check all Python scripts in strict mode. Use `ruff check scripts tools` and
`ruff format --check scripts tools` before opening a PR

## Feature ownership

Give each Vanilla patch a package under `features.<name>` and each mod adapter a package under `integrations.<name>`.
Put opt-in gameplay rules under `rules.<name>`. Keep the annotation in the root `package-info.java` and put Minecraft
patches in its `mixins` subpackage. State, commands and status providers live outside that subpackage

Keep live world state on its owning thread. For independent work, give a bounded worker queue its own inputs and apply
results on the owning thread in game order. Time input prep, queue delay and result handling.
Keep mob caps, spawn choices, collision callbacks, hopper transfers, scheduled block updates and entity creation on
the owning thread. Check who schedules chunk work, lighting and I/O before adding a worker. C2ME already handles
chunk serialization and I/O in the test pack

## Add a feature

### Patch with one mixin

For the portal patch, put this declaration in `features/portals/package-info.java` and place `PortalForcerMixin` in
`features/portals/mixins/`

```java
@MixinOption(description = "Reuse the current chunk while reading portal creation candidates")
package io.github.smolblackhole.takt.features.portals;

import io.github.smolblackhole.takt.config.MixinOption;
```

The package name gives the patch its config key `mixin.portals`. Gradle generates `takt.mixin.portals.mixins.json` for
its mixin package. To turn the patch off, set `mixin.portals=false` in `config/takt.properties` and restart

### Integration mixins

Put each adapter in `integrations/<mod>/mixins/<feature>`. For example, `lithium/mixins/explosionrays` needs
both `integration.lithium` and `mixin.explosionrays`. Gradle checks the package against the declared features.
Use `mixins/standalone` for a mod-specific fix with no vanilla feature, such as Carpet's fake player login

### Integration with status only

Spark declares its dependency in `integrations/spark/package-info.java`

```java
@Integration(modId = "spark", description = "Show Spark tick statistics when Spark is installed")
package io.github.smolblackhole.takt.integrations.spark;

import io.github.smolblackhole.takt.config.Integration;
```

`SparkIntegration` implements `TaktExtension` in the same package and supplies status and sample context. The generated
index lists it under `integration.spark` with no Mixin config. Use `requires` for additional mod IDs. Carpet needs
`fabric-networking-api-v1` to fill missing packet context keys for fake players. If the API is absent, `/takt status`
shows `integration.carpet=off (missing fabric-networking-api-v1)`

### Rule with settings

`rules/netherfarm/package-info.java` declares the farm rule and its settings loader

```java
@Rule(
        description = "Limit natural monster spawns below active farm stations",
        settings = FarmSettings.Loader.class)
package io.github.smolblackhole.takt.rules.netherfarm;

import io.github.smolblackhole.takt.config.Rule;
```

Gradle derives `rule.netherfarm` from the package. Rules default to off. For a rule with settings, implement
`RuleSettings.Loader` with a public no-argument constructor. The resolver calls it only after enabling the rule. A read
or validation failure disables the rule and reports the reason. Keep loaders safe to run before Minecraft initializes
its registries

Each server level selects its own stations from the immutable settings. See the [farm settings](server.md#farm-stations)
for the file format and roof lookup behavior

### From package to server

Gradle scans compiled classes, assigns each `@Mixin` and `TaktExtension` to its declared package and writes
`takt-features.json`, Fabric entrypoints and one Mixin config per feature with patches. It also generates the
[feature list](features.md) from that index. The build rejects duplicate IDs, conflicting declarations, unassigned
mixins and extensions without a public concrete class and public no-argument constructor

The Mixin plugin needs the activation decision before server initialization. `TaktConfig` loads the feature index once
and keeps an immutable list of decisions for the server lifetime. `ConfigFile` reads `config/takt.properties` and
appends missing options as comments. `FeatureResolver` checks the override first, then the default and required mods. An
explicit `false` skips dependency checks. Invalid values disable the feature and appear in the log

`/takt status` reads the startup decisions. `/takt config check` reads the file again and runs the same resolver without
writing options. It reports changes in activation and invalid values. Restart to apply changes to mixins and built-in
entrypoints

## Register extension commands

At server startup, `ExtensionRegistry` loads active built-in extensions and external add-ons. Each extension registers
into a private set of contributions. If registration throws, Takt logs the failure, discards that extension's commands
and providers, and continues with the next entrypoint

After registration, Takt freezes the provider lists. Command factories receive the complete sample context when the
dispatcher is built, including providers registered after Diagnostics

Add-ons register commands through `TaktExtension.Registration.command` in their `takt:extension` entrypoint. The factory
receives Minecraft's `CommandBuildContext` when the dispatcher is built. Return a Brigadier literal builder as you would
for a Fabric command

```java
registration.command(context -> Commands.literal("hello")
        .executes(command -> {
            command.getSource().sendSuccess(() -> Component.literal("Hello from the add-on"), false);
            return 1;
        }));
```

An add-on with mod ID `example_addon` exposes `/takt extensions example_addon hello`. The `/takt` operator permission
applies to the whole tree. Takt reads mod IDs from Fabric metadata and keeps the first registration for each name in a
namespace. Use `status` for `/takt status` and `sampleContext` for `/takt sample status`

Check the [server commands](server.md#measure-tick-time) against the output of your extension
