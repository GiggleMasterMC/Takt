# Contributing to Takt

[Development](docs/development.md) | [Experiments](docs/README.md#experiments) | [Benchmarks](docs/benchmarks/README.md)

Takt borrows a few habits from C++. Give mutable state one owner, keep lifetimes short and make costs visible
at the call site

## Development principles

Start with the simplest code that solves the current problem. Add an abstraction when it clarifies ownership
or removes a repeated decision. On a tick path, check what the abstraction costs after warm-up

Skip work whenever the result is already known. If one entity changes sections, update the affected counts.
Use a cache as a last resort. Identify its owner and account for builds, misses and invalidation

### Mechanical sympathy

Follow the data through the loop. If a scan chases references or boxes primitives, try a flat primitive array
and check cache locality. When reordering branches, test the hit and miss rates the server actually sees

Check what the JIT inlines and which allocations survive escape analysis. In the
[piston sweep](docs/experiments/pistons.md#piston-sweep-geometry), HotSpot C2 eliminated the temporary boxes
and iterator. Precomputing the boxes gave no consistent speedup across the full push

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

## How we optimize a tick

Pick one workload and one call site. Start with any profiles we already have

1. **Trace Minecraft.** Follow the caller through the loop and the callbacks it triggers. Identify what runs
   once per tick, per block and per entity. Note which callbacks can change the next iteration
2. **Check the installed mods.** Read their mixins and settings. Inspect the transformed method if hooks overlap.
   In the relevant [experiment](docs/README.md#experiments), note the versions, which mod handles each method
   and what runs with its patch disabled. Keep observations separate from ideas for a patch
3. **Find work we can drop.** Count calls and time the suspected operation. For a piston push, separate the
   entity search, the shape tests and the cost of moving each target. Which calls can we skip entirely?
4. **Stop early or update only what changed.** Can we reject the query before a chunk lookup, stop at the first
   match or update a counter as entities enter and leave a section?
5. **Check the algorithm and the math.** Look in Java, Minecraft and `takt.math` first. If a bit mask or sorted
   array fits, compare it with the original code. Include sorting and updates
6. **Add a permanent GameTest.** Cover the shortcut and the boundary where Minecraft takes over again.
   Use [shared fixtures](docs/development.md#run-gametests) for setup. Keep the expected result in the test
7. **Check the workload.** Change one thing. Run the scenario checks and use `--plan` to inspect the mod set,
   variants and JVM count. Identify the counters that must match before interpreting timing data
8. **Compare both orders.** Run [ABBA or BAAB](docs/benchmarks/README.md#compare-builds-under-load) from the
   same world. Each fresh JVM defaults to 7,200 warm-up and 2,400 measured ticks. For continuous TNT
   waves, use the [longer windows](docs/benchmarks/README.md#check-warm-up). Check equivalent work first.
   Report each pair, CPU time, allocations, p99 and the worst tick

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

Follow a spike when it recurs at the same event or follows the patch across both run orders. Compare calls per tick
and time per call downstream. A faster search can reach more candidates per second with the same checks per tick

Start with existing traces. If a specific question remains, use Spark for stacks or JFR for waits. Match the same
event across runs. For a delayed save, count and time writes that fell back to the tick thread

Keep all four runs. Report what remains unexplained. Keep a repeatable regression experimental until the fix passes
both orders. Add a [follow-up](TODO.md) only if you can name a check that distinguishes the likely causes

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
