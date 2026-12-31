# Takt development

[Experiments](docs/README.md#experiments) | [Contributing](CONTRIBUTING.md) | [Benchmarks](docs/benchmarks/README.md)

## Current work

Trace the [13-TNT outliers](docs/experiments/explosions.md#team-checks-in-13-tnt-waves) outside team checks.
Compare server cycles and elapsed time during wave setup and the rest of `ServerExplosion.explode`.
Split game event dispatch and mod hooks only if the spike repeats with extra server work

## Benchmarks

- [ ] Stabilize the [mixed combat fixture](docs/experiments/server-workloads.md#combat-timing).
      The stock pack recorded 58, 57, 57 and 57 husk kills in 2,400 ticks. Check buffs and target
      replacement before comparing timings
- [ ] Repeat combat timing on an idle host. GC pauses overlapped the two slowest hits in the last
      BAAB run. Check the other six hits above 6 ms for time outside inventory checks

## World generation

- [ ] Repeat the [Nether benchmark](docs/benchmarks/README.md#chunk-generation) with a prepared template cache.
      Keep both regions and the modpack fixed. Compare process CPU time, allocation samples and chunks per second
      against fresh starts while the background worker converts templates
- [ ] Recheck [first visits to mansion chunks](docs/experiments/worldgen.md#compact-templates) with fixed
      generation order on an idle host. Trace the two leaf litter blocks that varied within piece bounds
- [ ] Verify the [Piglin Camp pool](docs/experiments/worldgen.md#piglin-camp-junction) in an isolated pack.
      Check both camps and the hoglin jockey attachment separately from timing runs
- [ ] Check VMP and ModernFix spawn fallbacks after a full modpack reload

## TNT explosions

- [ ] Isolate [target reservation](docs/experiments/explosions.md#dense-entity-sections) on idle cores.
      Compare server CPU at the blast and outside it to explain the higher wave p99 in both orders
- [ ] Count the air check and nearby drops separately. Check for leftover TNT. The warm-up missed waves
      despite all blasts and extra pushes. The baseline missed one wave with the expected push count
- [ ] Verify pressure plate rearming in a block-ticking chunk without a manual reset. Match activation ticks
      and pre-blast positions. Separate initial drop velocity from knockback

## Entity tracking

- [ ] Check when `mixin.entitytracking` can reuse the tracked section. Cover crossings on all axes and teleports
- [ ] Trace [VMP staging and player scans](docs/experiments/tracking.md) at the 200-tick handoff.
      Check iterator allocation, entry lifetime, map writes, tracker replacement and player order

## Other workloads

- [ ] Measure retained heap and movement queue growth before changing capacity
- [ ] Trace repeated reads in a long water sorter across chunk boundaries. Check changing currents, pickup delay,
      item age, merges, pickup order, hopper timing, observer pulses and lighting after reload
- [ ] Time player writes, flushes and backup rotation separately. Test interrupted saves and recovery per filesystem
- [ ] Compare parallel dimensions under split load and a single farm. Check transfers and save ownership
- [ ] Count identical broadcasts after client transforms. Check Polymer, packet order, protocol state,
      XMMP traffic, ACKs, compression CPU and fair delivery during dimension changes

## Deferred Incendium work

The [castle floors](docs/experiments/worldgen.md#remaining-templates) at (-4096, -4096) loaded more slowly
despite faster conversion in the only A/B pair. Both builds lack the `incendium:castle/boom_room` template
referenced by the upstream `castle/house_2x1` pool

- [ ] Find a route that loads `sanctum/bottom` before adding it
- [ ] Check whether the [delayed burst](docs/experiments/worldgen.md#reactor-arena-and-lab) repeats
- [ ] Verify the Incendium blacksmith's TNT, special drops and follow-up functions under burst load
- [ ] Count Incendium clock and score lookups across dimensions. Check re-hits, expiry, unloaded holders and reloads

## Stress tests and benchmarks

- [ ] Reproduce the intermittent `PistonMovementTests.secondHalfStepMovesMixedStackIntoNextChunk` failure.
      The player stayed 0.005 blocks short of the chunk boundary on tick zero
- [ ] Combine a structure boundary and a sorter. Check piece hits, spawn lists, item flow and inventories
- [ ] Run the [Piglin Donjon](docs/benchmarks/piglin-donjon.md) with C2ME and the full pack on approach and loaded.
      Cross 0 or 400 mobs with 0 or 64 hoppers. Reset only test mobs so drops survive
- [ ] Count lookups, candidates and chunk waits. Match slow ticks to events. Keep timing thresholds out of GameTests
- [ ] Compare sorting and bit arithmetic with the [existing search](docs/experiments/worldgen.md#structure-piece-order)
- [ ] Repeat the [full-pack sprint](docs/benchmarks/full-pack.md) after tick path changes. Run the separate
      [server mod comparison](docs/benchmarks/server-mods.md) capped and uncapped once approved
