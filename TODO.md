# Takt development plan

[Documentation index](docs/README.md) · [Code conventions](CONTRIBUTING.md#code-conventions)

## Benchmark follow-up

- [ ] Run the [server mod comparison](docs/benchmarks/server-mods.md) with 7,200 warm-up ticks after approval.
      Record both orders for capped and uncapped runs and check the workload counts

## Phase 6. Review production code

- [x] Review [natural spawning](docs/experiments/worldgen.md#natural-spawning-in-the-full-modpack) after the
      refactor. The patch cut server CPU and allocation in both pairs
- [x] Check the [structure index](docs/benchmarks/piglin-donjon.md) against linear search in the Piglin Donjon.
      The lookup results matched at all 2,500 test positions
- [x] Remove the temporary file after a failed player write. The smoke tests verified the current save and backup
      byte for byte and checked the retry at the autosave deadline
- [x] Support uncapped stress runs with 7,200 warm-up and 2,400 measured ticks. Check fixture counts at each boundary
- [x] Add [queue tracing](docs/benchmarks/README.md#trace-movement-queues) and GameTests for movement folding, seeded
      spawning, pathfinding, portal creation and 64 concurrent hopper lanes. Compare indexed and linear box checks
- [x] Measure [movement queues](docs/experiments/entity-ticks.md#movement-queue-with-2304-36-stacks-moving-drops)
      with moving drops and Carpet players. Peak occupancy was one in both windows. No queues grew
- [x] Review [water channel returns](docs/experiments/entity-ticks.md#water-channel-returns). The return command
      runs outside the movement queue. Keep the current capacity and the batch return
- [x] Check [resting item collisions](docs/experiments/item-transport.md#resting-item-block-sweeps) with and without
      Lithium. Use its incremental section counts or the vanilla palette. Keep entity and border checks live
- [x] Run the sorter and resting drop GameTests with and without Lithium. Cover all six section faces,
      a moving piston and a boat entering and leaving the drop's box
- [x] Compare the [section shortcut](docs/experiments/item-transport.md#resting-item-block-sweeps) in both orders.
      The palette and counter paths each reduced server CPU and allocation against their own controls
- [x] Check [spacing and water currents](docs/experiments/item-transport.md#spacing-and-water-currents) in a
      straight channel. Keep individual positions
- [x] Align the five-tick return phase in the [water sprint](docs/experiments/item-transport.md#spacing-and-water-currents).
      Each run returned 55,296 drops. Keep `mixin.watercurrent` opt-in. Server CPU fell in A/B and rose in B/A
- [x] Check [shared routes](docs/experiments/pathfinding.md#shared-routes-between-zombies) across mobs.
      Two of 223 searches shared three steps with another mob. No two mobs made matching requests
- [x] Check [Nether roof farm paths](docs/experiments/pathfinding.md#nether-roof-gold-farm).
      No repeats at the entrances. The 34 repeats below them took 1.62 ms across 480 ticks. Keep the retries
- [x] Trace [first searches](docs/experiments/pathfinding.md#first-searches-at-the-entrances) at the farm.
      Neighbour checks took 83% of the six searches. Earlier limits changed partial routes. Keep the existing budget
- [x] Compare [block contacts](docs/experiments/entity-ticks.md#block-contacts-in-the-full-pack) in both orders.
      The peak without GC changed direction. The 40-tick pattern also occurred with the patch off
- [x] Measure [autosave](docs/experiments/player-saves.md#five-player-autosave-deadline) at a fixed deadline.
      Five early writes reduced the deadline peak in both pairs and raised overall p99
- [x] Retry failed [stats and advancement writes](docs/experiments/player-saves.md#failed-json-writes) at the
      autosave deadline. Verify the current NBT and both JSON files and skip players already saved successfully
- [x] Check [portal creation](docs/experiments/server-workloads.md#portal-creation-on-loaded-chunks) on loaded
      platforms. Both settings chose the same portals after confirming that the search area was ready
- [x] Compare [structure bounds](docs/experiments/worldgen.md#saved-nether-fortress-chunks) on saved chunks.
      Geometry matched. The first peak did not recur in the warmed run
- [x] Shift the [husk timer](docs/experiments/entity-ticks.md#husk-timer-and-combat) with 30 kills per window.
      The slow phase followed the next attack interval. Check combat and natural spawning before tuning the timer
- [x] Trace [inventory checks after a hit](docs/experiments/entity-ticks.md#inventory-checks-after-a-hit).
      Keep `mixin.inventory` opt-in. The trigger got faster while the median hit tick rose
- [x] Verify [award order and fixed loot](docs/experiments/entity-ticks.md#award-order-and-fixed-loot) in B/A.
      All 248 grants matched in order. Keep the filter opt-in because recurring revocations keep the full scan active
- [x] Compare the [Cauldron fix](docs/experiments/entity-ticks.md#inventory-filter-with-the-cauldron-fix)
      in both orders. The trigger median fell by 73% while hit p95 rose in both pairs. Keep `mixin.inventory` opt-in
- [x] Check [TNT visibility](docs/experiments/entity-ticks.md#tnt-explosion-visibility) at 100, 500 and 1,000 TNT.
      Skip rays in empty sections. All 302,840 hits matched. Keep `mixin.explosionvisibility` opt-in
- [x] Compare [primed TNT damage](docs/experiments/entity-ticks.md#primed-tnt-damage) at 10,000 TNT.
      Skip ineffective damage calculations and keep the original knockback path
- [x] Check [piston movement](docs/experiments/entity-ticks.md#piston-movement-during-a-sprint) with stacked TNT.
      Keep stationary contacts and skip the intermediate sweep for eligible single-axis pushes
- [x] Measure [piston ground reads](docs/experiments/entity-ticks.md#ground-lookup-after-a-piston-push)
      with 3,000 TNT. Skip unused reads on free horizontal pushes and preserve the speed factor
- [x] Check [piston sweep geometry](docs/experiments/entity-ticks.md#piston-sweep-geometry) with and without Lithium.
      Keep Minecraft's loop. C2 removes both temporary boxes per part. The prototype took longer to reach C2
      and saved no consistent time after warm-up. Moving the targets took about 90% of the measured time.
      Keep the piston head, slime and retracting honey GameTests
- [x] Trace [piston pushes and block contacts](docs/experiments/entity-ticks.md#inside-a-piston-push).
      Visit the adjacent cell directly for short axis pushes starting inside one cell. This skipped 1,000
      of 1,500 general sweeps per free push with 3,000 TNT. The stop control also sped up
- [x] Measure [collision lists](docs/experiments/entity-ticks.md#collision-lists-for-primed-tnt) with and without
      Lithium. Consume the Lithium sweeper once on straight horizontal TNT moves. Both vanilla trials allocated more
- [x] Trace [TNT-only sections](docs/experiments/entity-ticks.md#tnt-only-sections) without Lithium.
      Skip 17,994,000 TNT pair checks per two-tick push with 3,000 TNT. Cover boats, section changes
      and solid TNT subclasses in GameTests
- [x] Check [mixed TNT sections](docs/experiments/entity-ticks.md#mixed-tnt-sections) with one dropped item.
      Keep potential obstacles in section order and check boat movement across section boundaries
- [x] Check [dropped items beside TNT](docs/experiments/entity-ticks.md#dropped-items-beside-a-tnt-stack).
      Skip 384,000 item checks with 64 drops and 3,000 TNT. Keep solid item subclasses in the query
- [x] Measure [VMP player tracking](docs/experiments/entity-ticks.md#vmp-player-tracking) with 3,000 TNT.
      Skip the second scan once VMP has handled all trackers in range
- [x] Check [VMP staging](docs/experiments/entity-ticks.md#vmp-staging) with 3,000 TNT. Reuse unchanged sections
- [x] Check [explosion drops](docs/experiments/entity-ticks.md#explosion-drops) with Netherrack and block drops on.
      Skip full stacks and preserve drop order and positions
- [x] Check [TNT block rays](docs/experiments/entity-ticks.md#tnt-in-air-and-around-obsidian) with and without
      Lithium and VMP. Keep vanilla air order and random draws. Skip 9,663 of 10,000 Lithium walks in the burst
- [x] Share section tracking between vanilla and VMP. Check all four mod combinations and disabled patches
- [x] Check [tunnel bore release](docs/experiments/entity-ticks.md#lazy-chunk-detector) in a lazy chunk.
      Both builds needed a plate reset. Sixty explosions produced the same hits, pushes and remaining TNT position
- [x] Add [piston waves and paired bursts](docs/experiments/entity-ticks.md#piston-waves-and-10000-tnt).
      The repeat fell from 1,412 to 1,303 ms and from 1,162 to 875 ms. One run met the one-second target
- [ ] Isolate the small-wave regression. Compare the same 13-charge tick with the section scan and drop cursor
      gated separately. Check the live section lookup before changing the entity loop
- [ ] Check Incendium's scheduled entity initialization. Both builds hit the command limit at 10,000 TNT
- [ ] Verify automatic rearming after leaving the tunnel bore. The saved plate stayed powered in a lazy chunk
- [x] Trace [cold fortress loads](docs/experiments/worldgen.md#cold-load-with-path-and-wait-tracing) from the
      first request to completion. The 145 override checks took under 4 ms on one worker. Keep the checks
- [x] Compare [fortress entry](docs/experiments/worldgen.md#carpet-approach-without-chunky) with a single Carpet
      player and no Chunky task. Separate the load tick, the crossing and the time between tick starts
- [x] Report tick start intervals alongside tick durations. Repeat the
      [fortress route](docs/experiments/worldgen.md#tick-start-intervals) and compare gaps with JFR and chunk arrivals
- [ ] If the long park recurs outside GC, correlate the server thread's wake-up and scheduling times with JFR
- [ ] Follow the [profiling workflow](CONTRIBUTING.md#investigate-slower-ticks). Trace the caller and the work
      after each patch. Compare calls per tick and cost per call before choosing a change
- [ ] Wait for approval before starting benchmarks. Use the [comparison rules](CONTRIBUTING.md#before-opening-a-pr)
      to verify a candidate once the profile identifies the bottleneck
- [x] Review startup, config, the public API, extensions and commands. Check operator permissions, extension
      isolation, status output and config preview across restarts
- [x] Review the mixin entry points, integrations and farm rule. Check ownership of the per-world farm state,
      the per-server save window, the template cache and the per-structure piece index
- [ ] Measure repeated checks in the hot paths before moving validation out of a tick. Preserve the generated
      structure override check across resource reloads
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
