## Why

<!-- Link the issue or profile. What did you see, and how can we repro it? -->

## Before and after

<!-- What changed? Include the old and new behavior, config defaults and any compatibility impact -->

## Test setup

<!-- List the versions you actually ran. Link the full mod list for a large pack -->

- Minecraft / Fabric Loader / Java
- Mods and versions
- Takt config and workload

## Checks

<!-- Name each test or command, what you checked and the result.
Include in-game checks, reloads or GameTests where relevant -->

- [ ] `python -B -m tools.checks` passed
- [ ] Updated the docs and ran `./gradlew updateFeatureDocs` if a feature changed

<!-- What still needs a test? -->

## A/B results

<!-- Perf PRs only. Drop this section for other changes. Use the same starting world and workload.
Run A/B and B/A with 7,200 warm-up ticks and 2,400 measured ticks per JVM. Link all four runs -->

| Metric                      | Before | After |
| --------------------------- | ------ | ----- |
| Work completed / throughput |        |       |
| MSPT p95 / p99 / max        |        |       |
| CPU time per tick           |        |       |
| Allocations / memory use    |        |       |
| GC pauses                   |        |       |

<!-- Which events lined up with the slowest ticks? What did the rerun confirm or rule out?
Include unresolved spikes and link the traces -->
