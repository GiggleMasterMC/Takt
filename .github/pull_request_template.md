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

- [ ] `python scripts/check.py` passed
- [ ] Updated the docs and ran `./gradlew updateFeatureDocs` if a feature changed

<!-- What still needs a test? -->

## A/B results

<!-- Perf PRs only. Drop this section for other changes. Use the same starting world and workload.
Include both run orders and link the raw results -->

| Metric                      | Before | After |
| --------------------------- | ------ | ----- |
| Work completed / throughput |        |       |
| MSPT p95 / p99 / max        |        |       |
| CPU time per tick           |        |       |
| Allocations / memory use    |        |       |
| GC pauses                   |        |       |

<!-- Did the slowest ticks get worse? Line up the same event in both traces.
What caused the spike, and what did the rerun show? -->
