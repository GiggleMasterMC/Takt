# Develop Takt

[Documentation index](README.md)

Use JDK 25 and Python 3.11 or newer. For performance changes, follow the [benchmark guide](benchmarks/README.md)

## Run the project checks

Create a Python environment at the root of your Git checkout

```sh
python -m venv .local/venv
```

Activate it with `source .local/venv/bin/activate` on Linux or `.\.local\venv\Scripts\Activate.ps1` in PowerShell.
Install the dependencies and run the same checks as CI on Linux and Windows

```sh
python -m pip install -r requirements-dev.txt
python -B -m tools.checks
```

CI checks text, links, Python tests, GameTests, Spotless and builds of Takt and both probes.
Format Java with

```sh
./gradlew spotlessApply
```

On Windows, use `./gradlew.bat`. Install `build/libs/takt-<version>.jar` on the server.
Leave `takt-test-probe.jar` and `takt-benchmark-probe.jar` in `build/libs/` for local tests

After Gradle changes, run `python -B -m tools.checks.gradle` with cached dependencies to compare clean and
incremental builds, integration flags and the published feature list

## Run GameTests

`build` includes server GameTests. To run them separately, use

```sh
./gradlew runGameTest
```

The default server omits Lithium and VMP. Linux CI also tests

```sh
./gradlew runGameTest -PtestOptIns
./gradlew runGameTest -PtestOptIns -PwithLithium
./gradlew runGameTest -PtestOptIns -PwithVmp
./gradlew runGameTest -PtestOptIns -PwithLithium -PwithVmp
```

`-PtestOptIns` enables optional mixins and the farm rule. Gradle writes `takt.properties` and the
[test station](../src/gametest/fixtures/nether.properties) to `build/run/gameTestOptIns/config`.
Both mod flags accept `true` or `false`. For local VMP builds, replace `-PwithVmp` with `-PvmpJar=/path/to/vmp.jar`

Under `src/gametest/java`, add a public class with a public no-argument constructor and a public `@GameTest`
instance method. In `build/generated/takt-gametests/fabric.mod.json`, Gradle registers tests under
`fabric-gametest` and direct `TaktExtension` implementations under `takt:extension`.
Only the GameTest mod loads `gametest.mixins`

Totals include `minecraft:always_pass`. For individual results, pass
`-Dfabric-api.gametest.report-file=/absolute/path/to/report.xml` to the test JVM

Use one sequence per scenario and `thenWaitUntil` for multi-tick conditions. Share setup through fixtures
and keep expectations in the test.
Check prerequisites first. Minecraft can advance on the same tick after a failed `thenExecute` assertion

See the [sorter tests](experiments/item-transport.md#sorter-checks) for alignment and overflow.
Stress tests should check hopper stacks, flock size and remaining drops

## Run local integration tests

Set `JAVA_HOME` to JDK 25 or put it on `PATH`. Use a Fabric 26.3 server in `.local/fixtures/modpack` with
`libraries/`, `versions/26.3/server-26.3.jar`, `eula.txt` and a `mods/` directory containing Carpet and Fabric API.
`--fixture vanilla` selects `.local/fixtures/vanilla` with the same layout

After source changes, run `./gradlew jar testProbeJar` to build Takt and `takt-test-probe.jar` in `build/libs/`.
`--build path/to/takt.jar` selects another Takt build

```sh
python -B -m tools test --plan
python -B -m tools test
python -B -m tools test carpet --fixture vanilla
python -B -m tools test autosave --matrix --plan
python -B -m tools test registration --with-spark
python -B -m tools test config --with lithium
```

`--plan` resolves mods and overrides and counts JVMs including restarts without starting Minecraft.
Omit the scenario to run all four groups

- `autosave` compares staggered and vanilla saves. It checks backup rotation, temporary files, logout, restart
  and deadline retries after failed writes
- `carpet` joins a fake player and a local client together (Minecraft 26.3 protocol 777). Other cases omit
  Carpet or the networking module or disable the integration
- `config` checks invalid settings, previews, active values and exact file bytes across restarts
- `registration` checks add-on commands and disabled diagnostics or autosave. `--with-spark` adds a Spark case

Each case loads only required mods. `--with` and `--without` select top-level Fabric IDs in `mods/`.
Fabric handles bundled modules. `--matrix` requires Lithium and VMP for all four combinations

The [server runner](../tools/server/server.py) binds to `127.0.0.1` and creates a directory per case under
`.local/runs/`. Only restarts reuse the world. Startup checks `BLOCK_TRAVERSAL_PARITY_OK`, mods and feature status

Logs and snapshots go to `.local/results/tests/<environment>/<case>/`. Use `--output` to redirect them within
the checkout or `--keep-server` to inspect the working copy

Run `python -B -m pytest tools/checks/test_local_server.py` for server lifecycle tests or
`python -B -m pytest tools/checks` for all Python checks. Before a PR, run `pyright`, `ruff check tools`
and `ruff format --check tools` from the repository root

## Add a benchmark scenario

Add a module under `tools/scenarios/`. For example, `short_rows.py` can reuse the piston fixture

```python
from tools.fixtures.pistons import PistonLayout
from tools.scenarios.pistons import Pistons


class ShortRows(Pistons):
    description = "Two sticky blocks and a concrete tip per lane"
    layout = PistonLayout(sticky_blocks=2)
```

The filename sets the CLI name. Each public module defines one scenario with a no-argument constructor.
Discovery skips imported classes and files starting with `_`. Avoid import side effects.
Check mods, variants and JVM count with `python -m tools bench short-rows --plan`

A [Scenario](../tools/benchmark/scenario.py) writes its datapack in `build(pack)`. Use `validate(sample)` at
setup, after warm-up and after measurement. Check progress in `validate_run(initial, before, after, sprint)`

For stress packs, put block changes in `StressSetup.terrain`, entities in `spawn` and observations in `counters`.
Preserve summon and schedule order across fixtures such as [HopperBank](../tools/fixtures/hoppers.py).
Call `setup.write()` once after all fixtures contribute

Declare each [metric](../tools/benchmark/metrics.py) with its unit, role and source. Compare work before timings.
Use deltas for cumulative counters, snapshots for start and end counts and probe files for JVM measurements.
Diagnostics may vary by variant

Set `feature` for the A/B switch, `requires` for mod IDs and `probes` for instrumentation. Reserve `start(console)`
for commands between spawning and the first snapshot

Tick workloads default to sprint. `TickMode.FLEXIBLE` also allows paced ticks. Use `Prepared` for prebuilt
fixtures, `Generation` for chunk completion or `PacedScan` for fixed-order scans. Define `parameter` and
`with_load(value)` for [explicit load selection](benchmarks/README.md#compare-builds-under-load) independent
of the A/B switch

For a `Prepared` fixture, list each player's scoreboard objective in `actions`, as in [mixed](../tools/scenarios/mixed.py).
The probe reads the scores just before the first tick and after the last tick of each window

Implement `SampleProbe` in `src/benchmark/java/taktbench` with `@Probe("lane-count")`. Tag its mixins in
`taktbench.mixin` with `@ProbeMixin("lane-count")`. Run `./gradlew benchmarkProbeJar` and set
`probes = ("lane-count",)` in Python

The runner checks the JAR and passes IDs via `-Dtaktbench.probes`. Each interval gets fresh instances.
Write files only in `write`, outside measured ticks

## Feature ownership

The final package name sets the config key. For example, `@MixinOption` in `features/tnt/package-info.java`
defines `mixin.tnt`. Rays and visibility share `features/tnt/BlastGeometry.java` and put their hooks in
`features/tnt/mixins/`

Declare adapters in `integrations.<name>` and opt-in rules in `rules.<name>` using each root `package-info.java`.
Reserve `mixins` for Minecraft patches

The owning thread handles live world state, callbacks and results in game order. Give workers independent
inputs and a bounded queue. Measure preparation, queue delay and result handling. Check existing workers first.
C2ME already handles chunk serialization and I/O in the test pack

## Add a feature

### Patch with one mixin

Declare the patch in `features/portals/package-info.java` and put `PortalForcerMixin` in `features/portals/mixins/`

```java
@MixinOption(description = "Reuse the current chunk while reading portal creation candidates")
package io.github.smolblackhole.takt.features.portals;

import io.github.smolblackhole.takt.config.MixinOption;
```

Gradle generates `takt.mixin.portals.mixins.json` for `mixin.portals`. To disable it, set `mixin.portals=false` in
`config/takt.properties` and restart

### Grouped optimizations

Assign every mixin a local optimization ID. One mixin per ID defines the description and optional default.
For example, `ExplosionRaysMixin` declares `@Optimization(value = "rays", description = "...")`.
`ExplosionSourceAccessor` references only `@Optimization("rays")`

Each child gets a setting such as `mixin.tnt.rays`. Disabling the group blocks all children at startup

### Integration mixins

Gradle checks `integrations/<mod>/mixins/<feature>` against declared features. Grouped targets need the full
path. For example, `lithium/mixins/tnt/rays` requires Lithium, `integration.lithium`, `mixin.tnt` and `mixin.tnt.rays`.
Use `mixins/standalone` for fixes without a vanilla feature, such as Carpet's fake player login

### Integration with status only

Spark declares its dependency in `integrations/spark/package-info.java`

```java
@Integration(modId = "spark", description = "Show Spark tick statistics when Spark is installed")
package io.github.smolblackhole.takt.integrations.spark;

import io.github.smolblackhole.takt.config.Integration;
```

In the same package, `SparkIntegration` implements `TaktExtension` for status and sample context.
`integration.spark` needs no Mixin config

List additional mod IDs in `requires`. Carpet needs `fabric-networking-api-v1` for fake player packet context.
Without it, `/takt status` shows `integration.carpet=off (missing fabric-networking-api-v1)`

### Rule with settings

`rules/netherfarm/package-info.java` declares the farm rule and its settings loader

```java
@Rule(
        description = "Limit natural monster spawns below active farm stations",
        settings = FarmSettings.Loader.class)
package io.github.smolblackhole.takt.rules.netherfarm;

import io.github.smolblackhole.takt.config.Rule;
```

Rules such as `rule.netherfarm` default to off. Implement `RuleSettings.Loader` with a public no-argument
constructor. The resolver calls it only for enabled rules and may run before Minecraft initializes its registries.
If reading or validation fails, Takt disables the rule and reports the reason

Each level selects stations from immutable settings. See [farm settings](server.md#farm-stations) for the
file format and roof lookup

### From package to server

Gradle writes `takt-features.json`, Fabric entrypoints and one Mixin config per group.
The [feature list](features.md) and [benchmark runner](benchmarks/README.md) identify children by `parent`.
Duplicate IDs, conflicting declarations and unassigned mixins fail the build.
Extensions require a public concrete class with a public no-argument constructor

Before server initialization, `TaktConfig` loads the index and stores activation decisions.
`ConfigFile` reads `config/takt.properties` and appends missing options as comments.
`FeatureResolver` logs invalid values and checks children only for active groups

`/takt status` shows startup decisions. `/takt config check` previews changes without writing the file.
Restart to apply them

## Register extension commands

`ExtensionRegistry` loads active built-ins and add-ons at startup. If registration throws, Takt logs the
error, discards that extension's contributions and continues

Use `TaktExtension.Registration.command` in the `takt:extension` entrypoint. After registration, Takt freezes
the provider lists. Each factory receives the complete sample context and Minecraft's `CommandBuildContext`
and returns a Brigadier literal builder

```java
registration.command(context -> Commands.literal("hello")
        .executes(command -> {
            command.getSource().sendSuccess(() -> Component.literal("Hello from the add-on"), false);
            return 1;
        }));
```

For mod ID `example_addon`, this registers `/takt extensions example_addon hello`. The `/takt` operator permission
covers the tree. Takt reads IDs from Fabric metadata and keeps the first registration per name and namespace.
Use `status` for `/takt status` and `sampleContext` for `/takt sample status`

Check the [server commands](server.md#measure-tick-time) against the output of your extension
