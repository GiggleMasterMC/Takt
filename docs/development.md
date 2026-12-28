# Develop Takt

[Documentation index](README.md)

Use JDK 25 and Python 3.11 or newer. For performance changes, follow the [benchmark guide](benchmarks/README.md)

## Run the project checks

From the root of a Git checkout, create a local Python environment

```sh
python -m venv .local/venv
```

Activate it with `source .local/venv/bin/activate` on Linux or `.\.local\venv\Scripts\Activate.ps1` in PowerShell.
Install the test dependencies and run the same checks as CI on Linux and Windows

```sh
python -m pip install -r requirements-dev.txt
python -B -m tools.checks
```

This checks text files and links, runs pytest on `tools/checks` and builds Takt and both probes.
Gradle also runs GameTests and Spotless. Format Java with

```sh
./gradlew spotlessApply
```

On Windows, use `./gradlew.bat` in PowerShell or Command Prompt. Install `build/libs/takt-<version>.jar` on your server.
Keep `takt-test-probe.jar` and `takt-benchmark-probe.jar` in `build/libs/` for local tests

After changing Gradle tasks, run `python -B -m tools.checks.gradle` with the dependencies cached locally.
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
Omit `-PtestOptIns` to test the same four combinations with the default settings.
Both mod flags accept `true` or `false`. For a local VMP build, replace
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

## Run local integration tests

Set `JAVA_HOME` to JDK 25 or put it on `PATH`. Use an installed Fabric 26.3 server in `.local/fixtures/modpack`
with `libraries/`, `versions/26.3/server-26.3.jar`, `eula.txt` and a `mods/` directory containing Carpet and Fabric API.
Use `--fixture vanilla` to select `.local/fixtures/vanilla` with the same layout

The tests use the current Takt JAR and `takt-test-probe.jar` from `build/libs/`. Build them with
`./gradlew jar testProbeJar` after source changes. Pass `--build path/to/takt.jar` to test another Takt build

```sh
python -B -m tools test --plan
python -B -m tools test
python -B -m tools test carpet --fixture vanilla
python -B -m tools test autosave --matrix --plan
python -B -m tools test registration --with-spark
python -B -m tools test config --with lithium
```

`--plan` resolves the selected mods and overrides and counts JVMs including restarts without starting Minecraft.
Omit the scenario to run all four groups

- `autosave` checks ordinary and failed writes, backup rotation, temporary files, logout and restart. It compares
  staggered saves with vanilla timing and checks that an early write failure retries at the deadline
- `carpet` joins a fake player and a local network client together. The other cases omit Carpet, omit the
  networking module or disable the integration. The login probe uses Minecraft 26.3 protocol 777
- `config` checks an invalid setting, previews edits and verifies active settings and exact file bytes across restarts
- `registration` checks add-on commands and the effects of disabling diagnostics or autosave.
  `--with-spark` adds a case with Spark installed

Each case starts with only its required mods. Add or exclude top-level Fabric IDs with `--with` and `--without`.
Put the requested JARs in the fixture's `mods/` directory. Fabric handles bundled modules. `--matrix` runs each
case without either optional mod, with Lithium, with VMP and with both. It requires both JARs in the fixture

Integration tests and benchmarks share [the server runner](../tools/server/server.py). Each case gets a fresh
directory under `.local/runs/`. Only restarts within that case reuse the world. The server binds to `127.0.0.1`.
Each start checks `BLOCK_TRAVERSAL_PARITY_OK`, the loaded mods and feature status. Logs and runtime snapshots go to
`.local/results/tests/<environment>/<case>/`. Use `--output` to choose another results directory in the checkout
and `--keep-server` to inspect the working copy after a run

To exercise process startup, timeout handling and cleanup without Minecraft, run
`python -B -m pytest tools/checks/test_local_server.py`. For all Python checks without Gradle, run
`python -B -m pytest tools/checks`. Run `pyright`, `ruff check tools` and `ruff format --check tools` from the
repository root before opening a PR

## Add a benchmark scenario

Add one public file under `tools/scenarios/`. For example, `short_rows.py` can reuse the piston fixture

```python
from tools.fixtures.pistons import PistonLayout
from tools.scenarios.pistons import Pistons


class ShortRows(Pistons):
    description = "Two sticky blocks and a concrete tip per lane"
    layout = PistonLayout(sticky_blocks=2)
```

Run `python -m tools bench short-rows --plan` to check the mods, A/B variants and JVM count.
The filename supplies the CLI name. Each public module defines one concrete scenario with a no-argument
constructor. Discovery ignores imported classes and files starting with `_`. Keep imports free of side effects

For a different workload, implement [Scenario](../tools/benchmark/scenario.py). Use `build(pack)` to write the
datapack and `validate(sample)` to check cumulative work at setup, after warm-up and after measurement.
`validate_run(initial, before, after, sprint)` checks progress across intervals. Keep run state in the world and snapshots

For a stress pack, put block changes in `StressSetup.terrain`, entities in `spawn` and observations in
`counters`. Call `setup.write()` once after all fixtures have contributed their commands.
[HopperBank](../tools/fixtures/hoppers.py) uses the same layout for locked and active lanes.
Keep the order of summons and scheduled functions stable when combining fixtures

Declare each [metric](../tools/benchmark/metrics.py) with its unit, role and source. Compare work before timings.
Use deltas for cumulative counters, snapshots for start and end counts and probe files for JVM measurements.
Diagnostics can differ between variants. Offline reports read the schema from `benchmark.json` and check the
completion marker against the recorded workload. Runs without a saved schema need a new measurement

Set `feature` for the default A/B switch, `requires` for mod IDs and `probes` for extra instrumentation.
Use `start(console)` only for commands needed between spawning and the first snapshot

Tick workloads default to sprint. Choose `TickMode.FLEXIBLE` to allow paced ticks and sprint. Use `Prepared`
for sites built once in the fixture, `Generation` for chunk completion or `PacedScan` for fixed-order scans.
Keep a load parameter separate from the A/B switch. Define `parameter` and `with_load(value)` to support
[explicit load selection](benchmarks/README.md#compare-builds-under-load)

For JVM instrumentation, implement `SampleProbe` in `src/benchmark/java/taktbench` and add `@Probe("lane-count")`.
Tag its mixins under `taktbench.mixin` with `@ProbeMixin("lane-count")`. Run `./gradlew benchmarkProbeJar` and set
`probes = ("lane-count",)` in the Python scenario. Gradle generates the factories, mixin list and ID catalog.
The runner checks the selected JAR and passes the IDs through `-Dtaktbench.probes`. Each interval gets new
probe instances. Keep file writes in `write` so they stay outside the measured ticks

## Feature ownership

Gradle uses the last package name for the config key. The `@MixinOption` in `features/tnt/package-info.java`
owns `mixin.tnt`. Rays and visibility share `features/tnt/BlastGeometry.java`. Their hooks live side by side
in `features/tnt/mixins/`

Put each mod adapter under `integrations.<name>`.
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

### Grouped optimizations

Give each optimization a local ID. One mixin defines it with a description and an optional default.
All other mixins for that switch reference the ID alone. For example, `ExplosionRaysMixin` declares
`@Optimization(value = "rays", description = "...")` and `ExplosionSourceAccessor` uses `@Optimization("rays")`

Gradle generates one Fabric config for the group and a setting for each child, such as `mixin.tnt.rays`.
Every mixin in a group needs an assignment. A disabled group blocks all its children at startup

### Integration mixins

Put each adapter in `integrations/<mod>/mixins/<feature>`. Use the full path for a grouped target.
The adapter in `lithium/mixins/tnt/rays` requires Lithium, `integration.lithium`, `mixin.tnt` and
`mixin.tnt.rays`. Gradle checks the package against the declared features.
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

Gradle scans compiled classes and writes `takt-features.json`, Fabric entrypoints and Mixin configs.
Each group owns one Mixin config. Its children carry a `parent` ID in the index. The [feature list](features.md)
and the [benchmark runner](benchmarks/README.md) read that ID to identify groups.
The build rejects duplicate IDs, conflicting declarations, unassigned mixins and extensions without a public
concrete class and public no-argument constructor

The Mixin plugin needs the activation decision before server initialization. `TaktConfig` loads the feature index once
and keeps an immutable list of decisions for the server lifetime. `ConfigFile` reads `config/takt.properties` and
appends missing options as comments. `FeatureResolver` validates each override and logs invalid values.
It resolves the group before its children. Only children with an active parent can reach the checks for
their own switch and required mods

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
