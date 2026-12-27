# Takt development

[Experiments](docs/README.md#experiments) | [Contributing](CONTRIBUTING.md) | [Benchmarks](docs/benchmarks/README.md)

## Current work

Finish the piston checks, then trace the allocations in [explosion visibility](#tnt-explosions)

## Piston movement

- [ ] Measure [empty side branches](docs/experiments/pistons.md#connected-blocks) under sustained farm load
      with and without Lithium. Compare skips per tick, resolver time and complete strokes
- [ ] Fill the gaps in the piston GameTests. Cover extension and retraction, blocked strokes, vertical pushes,
      slime and honey assemblies, flying machines and chunk or section crossings with drops, mobs, players and TNT.
      Run both Lithium configurations

## TNT explosions

- [ ] Trace the extra 4.4 GB allocated in some 10,000 TNT bursts with Lithium and Polymer.
      Compare `mixin.explosionvisibility` off and on. Follow `getSeenPercent` through Lithium's raycast to
      `BlockBehaviour.getCollisionShape` and Polymer's callback. Check which allocations survive JIT compilation.
      If a shortcut pays off, verify it locally in A/B and B/A with matching damage, knockback and block changes
- [ ] Count duplicate `getChunkNow` calls from `emptySection` into `inspect` per target.
      Keep [visibility](docs/experiments/explosions.md#visibility-between-charges) live across damage callbacks
- [ ] Isolate the [13-charge slowdown](docs/experiments/explosions.md#small-tnt-waves) on detonation ticks.
      Separate entity lookup, visibility fallback and block work from wave setup. Check drop order, counts,
      positions and cost for zero or one stack
- [ ] Check [entity queries](docs/experiments/explosions.md#damage-and-knockback) for redundant processing.
      Match target order, damage, knockback and resulting velocities
- [ ] Trace the [first ray](docs/experiments/explosions.md#block-rays-and-chunk-reads) into each missing chunk
      with and without Lithium. Match block damage and the next random draw
- [ ] Verify pressure plate rearming in a block-ticking chunk without a manual reset. Match activation ticks
      and pre-blast positions. Separate initial drop velocity from knockback
- [ ] Verify the Incendium blacksmith's TNT, special drops and follow-up functions under burst load

## Entity tracking

- [ ] Check when `mixin.entitytracking` can reuse the tracked section. Cover crossings on all axes and teleports
- [ ] Trace [VMP staging and player scans](docs/experiments/tracking.md) at the 200-tick handoff.
      Check iterator allocation, entry lifetime, map writes, tracker replacement and player order

## Other workloads

- [ ] Measure retained heap and movement queue growth before changing capacity
- [ ] Trace repeated reads in a long water sorter across chunk boundaries. Check changing currents, pickup delay,
      item age, merges, pickup order, hopper timing, observer pulses and lighting after reload
- [ ] Count Incendium clock and score lookups across dimensions. Check re-hits, expiry, unloaded holders and reloads
- [ ] Separate storage, template conversion and C2ME handoff on [cold loads](docs/experiments/worldgen.md#chunk-access).
      Trace dependencies by chunk and status. Compare saved and new chunks with one to three workers.
      Check generation, lighting, delivery, VMP and ModernFix spawn fallbacks and template overrides after reload
- [ ] Time player writes, flushes and backup rotation separately. Test interrupted saves and recovery per filesystem
- [ ] Compare parallel dimensions under split load and a single farm. Check transfers and save ownership
- [ ] Count identical broadcasts after client transforms. Check Polymer, packet order, protocol state,
      XMMP traffic, ACKs, compression CPU and fair delivery during dimension changes

## Stress tests and benchmarks

- [ ] Combine a structure boundary and a sorter. Check piece hits, spawn lists, item flow and inventories
- [ ] Run the [Piglin Donjon](docs/benchmarks/piglin-donjon.md) with C2ME and the full pack on approach and loaded.
      Cross 0 or 400 mobs with 0 or 64 hoppers. Reset only test mobs so drops survive
- [ ] Count lookups, candidates and chunk waits. Match slow ticks to events. Keep timing thresholds out of GameTests
- [ ] Compare sorting and bit arithmetic with the [existing search](docs/experiments/worldgen.md#structure-piece-order)
- [ ] Repeat the [full-pack sprint](docs/benchmarks/full-pack.md) after tick path changes. Run the separate
      [server mod comparison](docs/benchmarks/server-mods.md) capped and uncapped once approved
