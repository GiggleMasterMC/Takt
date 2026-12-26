# Contributing to Takt

Parent: [Project README](README.md)

## Find the hot path

Profile the workload. Count calls and measure time per tick. Can we skip the chunk lookup or stop at the first match?
Check that before tuning the loop or cutting allocations

Check Java, Minecraft and `takt.math` first. A custom implementation is fine for a single call site if it skips work or
speeds up that path. Document the assumptions and check parity at the boundaries. For block coordinates, test negative
positions and exact block edges

Use a cache only after checking whether an early return or an existing incremental counter can skip the work. If a
cache still helps, identify its owner, invalidation events and cost on misses

Benchmark bit tricks and sorted arrays against the existing code. Count the sort, cache builds and invalidations. For
async work, include the copy, queue time and the cost of applying the result on the owning thread

## Preserve game behavior

Check the result and the order of operations. A spawn patch must preserve candidate order and random draws. For an item
sorter, check which items reach each inventory. For saves, check what the player gets back after a reload

Keep gameplay changes behind a rule that server operators explicitly enable. See
[feature ownership](docs/development.md#feature-ownership) for where to put the code. Resolve dependencies and
settings once at startup through `TaktConfig`. Check that `/takt status` explains why a feature is off

Keep regression and boundary cases in GameTests. Run the A/B separately

Keep the vanilla path usable on its own. If another mod replaces the loop, put the hook in its integration and share
the calculation. Check which path actually runs when the mod disables that patch. Test each mod alone and together
before relying on shared state

## Code conventions

Keep ownership, lifetime and costs visible at the call site. Apply these C++ conventions in Java 25

- After moving or removing files, remove empty source directories and check the parent packages for leftover folders
- Name functions for their job at the call site. Use distinct verbs for distinct operations, such as
  `createConfigCommand` and `previewRestart`. Avoid pairs that differ only in word order
- Give each piece of mutable state one owner. Publish immutable values after validation. Use records for data, enums for
  closed sets of states and named constants for limits and units
- Prefer concrete types, composition and direct calls. Introduce an interface for a real boundary such as the public
  `TaktExtension` API. Keep loggers local to the class that handles the failure
- Use early returns for disabled features and errors. Keep the normal path flat. Use named locals for intermediate
  results and extract a function when it owns a distinct operation
- Keep callbacks short. A command builder declares the tree, arguments and permissions. A named handler does the work,
  handles failures and returns the Brigadier result
- Use try-with-resources for scoped cleanup. Validate external input once at the boundary. Keep structured failure
  reasons until the log or chat output
- Use direct data access in tick paths. Check copies, lookups, callbacks and synchronization
- Keep world state on its owning thread. For async work, account for input copies, queue time and applying the result in
  game order
- Explain invariants and tradeoffs in comments

### Command example

Use `TaktConfigCommand.create` as the pattern for new commands. Keep the callback to a single call after Spotless runs

```java
public static LiteralArgumentBuilder<CommandSourceStack> create(TaktConfig config) {
    var check = Commands.literal("check");
    check.executes(ctx -> previewRestart(ctx.getSource(), config));
    return Commands.literal("config").then(check);
}

private static int previewRestart(CommandSourceStack source, TaktConfig config) {
    try {
        var preview = config.preview();
        return showChanges(source, config.features(), preview);
    } catch (IOException | IllegalArgumentException failure) {
        LOGGER.warn("Could not read takt.properties", failure);
        source.sendFailure(Component.literal("Cannot read takt.properties. See the server log"));
        return 0;
    }
}
```

## Before opening a PR

Run the [project checks](docs/development.md#run-the-project-checks). Use the
[PR template](.github/pull_request_template.md) to describe the change, how you tested it in-game or after reloading the
world, and what still needs a test

To verify a patch, run A/B and B/A. Give each fresh JVM 7,200 warm-up ticks and 2,400 measured
ticks. Start from the same world and change one thing. Check that the workload stays active for all 9,600 ticks

Report both pairs separately. Include Minecraft and mod versions, work completed, throughput, p95, p99, max MSPT, CPU
time and allocations per tick. Follow the [benchmark guide](docs/benchmarks/README.md#compare-builds-under-load)

## Investigate slower ticks

Start with the call site and an existing profile. Follow the work through Minecraft and the other mods. Check how
often the caller reaches the next step and how much time that step takes per call. A faster search can reach more
candidates per second even when the number of checks per tick stays flat

If the profile leaves a specific question open, capture one short run with the workload active. Use Spark for
call stacks and JFR for waits. Match the same event across traces, such as a save deadline or a player entering
a new chunk. For a delayed save, count and time the writes that fell back to the tick thread

Use one focused comparison to test the suspected cause. Check the work completed and the time per tick before
choosing a fix. If the result is unclear, say what the measurements can't explain. Put a follow-up in
[TODO](TODO.md) only when you can name a check that distinguishes the causes

Investigate a slower peak when it recurs at the same event or follows the patch across both orders. Keep all runs
in the report and keep a repeatable regression experimental until the fix passes both orders

## Update the docs

Give each result one home. Link to it wherever else it matters

- Keep commands and settings in the [server guide](docs/server.md). Edit feature descriptions in
  `package-info.java` and run `./gradlew updateFeatureDocs`
- Keep setup, controls and full run tables in [benchmarks](docs/benchmarks/README.md). The project README
  can quote a result with its baseline, workload and a link to the report
- Update the relevant [experiment](docs/README.md#experiments) in place. Cover one question per section.
  State the decision, the baseline and what changed. Report behavior checks separately from timing.
  Keep the measurement that ruled out each alternative and any limits on the conclusion
- Keep open work in [TODO](TODO.md). Remove completed entries once the result is documented

Wrap Markdown at 120 characters. Keep links intact. Check table widths after alignment. Use short headers
and values. Put shared units above the table and explain results below it. Use lists for full sentences
