# Contributing to Takt

[Development](docs/development.md) | [Experiments](docs/README.md#experiments) | [Benchmarks](docs/benchmarks/README.md)

Give mutable state one owner, keep lifetimes short and make costs visible at the call site

## Development principles

Start simple. Add abstractions to clarify ownership or remove repeated decisions. Measure their cost on the
tick path after warm-up

Skip work when the result is known. Update only affected counts. Use a cache as a last resort. Identify its owner and
account for builds, misses and invalidation

### Mechanical sympathy

Try flat primitive arrays when scans chase references or box values. Check cache locality and test branch
order with realistic hit and miss rates

Check JIT inlining and escape analysis. HotSpot C2 eliminated the temporary boxes and iterator in the
[piston sweep](docs/experiments/pistons.md#piston-sweep-geometry)

## Code conventions

- Give distinct operations distinct verbs. Avoid pairs like `configCheck` and `checkConfig`
- Prefer concrete types, composition and direct calls. Reserve interfaces for real boundaries such as `TaktExtension`
- Validate input once, then publish immutable values. Use records for data, enums for closed sets and named
  constants for units and limits
- Keep control flow flat with early returns and named locals. In [TaktConfigCommand][command], `create` builds
  the tree and `previewRestart` handles errors and returns the result
- Use try-with-resources for cleanup. Keep failures structured until the owning class logs them or reports them in chat
- Keep world state on its owning thread. For async work, measure copying, synchronization, queue time and the cost
  of applying results in game order
- Explain invariants and tradeoffs in comments

## Optimizing a tick

Pick one workload and one call site. Start with existing profiles

1. **Trace Minecraft.** Follow the caller through the loop. Separate work per tick, block and entity.
   Identify callbacks that can change the next iteration
2. **Check the installed mods.** Read mixins and settings. Inspect transformed methods where hooks overlap.
   Record versions, method ownership and behavior with patches disabled in the
   [experiment](docs/README.md#experiments). Separate observations from proposals
3. **Find redundant work.** Count calls and time the suspected operation
4. **Stop early or update only what changed.** Look for avoidable chunk lookups, first matches and counts
   you can update incrementally
5. **Check the algorithm and the math.** Check Java, Minecraft and `takt.math` first. Compare alternatives
   with the original, including sorting and updates
6. **Add a permanent GameTest.** Test the shortcut and its fallback boundary.
   Use [shared fixtures](docs/development.md#run-gametests) for setup. State the expected result in the test
7. **Check the workload.** Change one thing. Run scenario checks and inspect mods, variants and JVM count
   with `--plan`. Decide which counters must match
8. **Compare both orders.** Run [ABBA or BAAB](docs/benchmarks/README.md#compare-builds-under-load) from the
   same world. Each fresh JVM defaults to 7,200 warm-up and 2,400 measured ticks. Use
   [longer windows](docs/benchmarks/README.md#check-warm-up) for continuous TNT waves.
   Verify equivalent work before reporting CPU time, allocations, p99 and the worst tick per pair

## Preserve game behavior

Check order as well as output. For spawning, compare candidate order and random draws. For a sorter, check each
inventory. For saves, check what the player gets back after a reload. Test negative coordinates and exact block edges

Keep the vanilla path working. If a mod replaces the loop, put the hook in its integration and share the calculation.
Test with the mod absent, with its patch disabled and with it enabled. Test interacting mods alone and together

Test shortcuts with subclasses and with mods that patch the original class directly. An exact class check still
passes when a mixin changes the method the shortcut skips

Put gameplay changes behind an opt-in [rule](docs/development.md#feature-ownership). Resolve settings and dependencies
once in `TaktConfig` at startup. Check that `/takt status` explains why a feature is off

## Investigate slower ticks

Investigate spikes that recur at the same event or follow the patch in both orders. Compare downstream calls
per tick and time per call at that event across runs. Start with existing traces, then use Spark for stacks
or JFR for waits if needed

Retain all four runs and report unexplained spikes. If a regression repeats, the patch stays experimental until
the fix passes both orders. Add a [follow-up](TODO.md) only with a check that distinguishes likely causes

## Writing up experiments

Use only the sentences needed to explain the result. Four or five usually suffice.
Name the change and workload, show the measurements in a table and explain the decision.
Skip numbers already in the table and details that didn't affect the conclusion

Use past tense for measurements and present tense for what Takt does. State the
[baseline](docs/README.md#experiments) once per page. Report deviations and untested cases.
Put follow-up work in [TODO](TODO.md)

Omit the Oxford comma throughout the docs

## Before opening a PR

Run the [project checks](docs/development.md#run-the-project-checks). List versions, tests and gaps in the
[PR template](.github/pull_request_template.md). For performance changes, report each pair separately.
Include work completed, throughput, p95, p99 and max MSPT, CPU time and allocations per tick

- Remove empty source directories after moving or deleting files
- Record the decision, evidence and limits in the same experiment. Remove completed work from [TODO](TODO.md)
- Keep setup and run tables in [benchmarks](docs/benchmarks/README.md). Link README numbers to the workload and baseline
- Put commands and settings in the [server guide](docs/server.md). Edit feature descriptions in `package-info.java`
  and run `./gradlew updateFeatureDocs`

Wrap Markdown at 120 characters. Keep links intact. Check table widths after alignment. Use short headers and values,
put shared units above the table and move explanations below it

[command]: src/main/java/io/github/smolblackhole/takt/commands/TaktConfigCommand.java
