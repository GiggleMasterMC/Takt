# Takt development plan

[Documentation index](docs/README.md) · [Code conventions](CONTRIBUTING.md#code-conventions)

## Benchmark follow-up

- [ ] Run the [server mod comparison](docs/benchmarks/server-mods.md) with 7,200 warm-up ticks after approval.
      Record both orders for capped and uncapped runs and check the workload counts

## Phase 6. Review production code

- [x] Remove the temporary file after a failed player write. The smoke tests verified the current save and backup
      byte for byte and checked the retry at the autosave deadline
- [x] Support uncapped stress runs with 7,200 warm-up and 2,400 measured ticks. Check fixture counts at each boundary
- [x] Add [queue tracing](docs/benchmarks/README.md#trace-movement-queues) and GameTests for movement folding, seeded
      spawning, pathfinding, portal creation and 64 concurrent hopper lanes. Compare indexed and linear box checks
- [x] Measure [movement queues](docs/experiments/entity-ticks.md#movement-queue-with-2304-36-stacks-moving-drops)
      with moving drops and Carpet players. Peak occupancy was one in both windows. No queues grew
- [ ] Check whether drops in a straight water channel keep their spacing. Count consecutive ticks with the same
      displacement and how often collisions, hoppers, players or chunk boundaries require individual positions.
      If runs are long enough, compare a shared offset against per-item movement. Check pickup, merging and reload
- [ ] Check how often mobs share a path segment. Test reuse only if navigation rules, goals and block changes
      allow the same route. Compare path results and cost per search
- [ ] Compare `mixin.blockcontacts` next, then autosave, portals and structure bounds in their own workloads
- [ ] Apply the [comparison rules](CONTRIBUTING.md#before-opening-a-pr) to each patch. Investigate outliers and
      repeat both orders after a fix. If throughput improves but max MSPT rises, trace the longest tick and fix
      any repeatable regression before accepting the change. Wait for approval before starting benchmarks
- [ ] Review startup, config, the public API, extensions and commands. Flatten builders and callbacks. Check permissions
      and ownership of mutable state
- [ ] Review each optimization, integration and rule with its mixins. Trace how state is created, used and released.
      Move repeated validation out of tick paths when inputs stay valid
- [ ] Share operations with the same contract. Keep feature-specific decisions in the owning module. Check `takt.math`
      before adding another calculation
- [ ] Count redundant lookups, allocations, copies and synchronization. Preserve game results, order, random draws
      and save safety
- [ ] Run focused tests before and after each change. Run the full GameTest and smoke suites after shared fixture edits
- [ ] Repeat the [full-pack sprint](docs/benchmarks/full-pack.md) after tick path changes. Match warm-up and compare
      p99, CPU and allocation in both orders

## Phase 7. Build a repeatable stress test

- [ ] Combine the structure boundary and sorter cases. Check structure hits, spawn lists, item flow and inventories
- [ ] Run the [Piglin Donjon](docs/benchmarks/piglin-donjon.md) with C2ME and the full pack. Cross 0 or 400 mobs with
      0 or 64 hoppers. Test each combination on approach and with loaded chunks. Reset only test mobs so drops survive
- [ ] Count lookups, candidates per lookup and chunk waits. Compare p95, p99, max, CPU, allocations and GC. Keep
      timing thresholds out of GameTests
- [ ] Match slow ticks to the same events in both traces. Check preceding ticks, isolate the cause and repeat the A/B
- [ ] Benchmark sorting and bit arithmetic against the existing code under realistic load. Check the
      [worldgen trials](docs/experiments/worldgen.md#code-paths) before revisiting Y sorting or early exits

## Phase 8. Review and finish

- [ ] Run the stress test and [project checks](docs/development.md#run-the-project-checks). Record results and open
      issues for each phase
- [ ] Keep [experiments](docs/README.md#experiments) and the next tests for each topic current.
      Commit, push and deploy only on explicit request
