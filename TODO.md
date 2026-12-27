# Takt development

[Experiments](docs/README.md#experiments) | [Contributing](CONTRIBUTING.md) | [Benchmarks](docs/benchmarks/README.md)

## Current work

Next, trace [cold chunk requests](#chunk-access-across-workloads) by caller and status.
Compare structure loading with TNT activation before [TNT explosions](#tnt-explosions)

## Review production code

### Piston movement

Work down this list in order

1. [x] Keep the [part loop](docs/experiments/pistons.md#small-farm-pushes). Reusing the first sweep slowed
   both head steps with eight drops, with and without Lithium. The warmed loop allocated 0 B with parts
   supplied. Revisit `toAabbs()` only if a farm profile points there. Rod and callback GameTests passed
2. [x] Keep the [original lookup](docs/experiments/pistons.md#empty-piston-searches). One drop at a chunk
   edge left 126 of 128 searches empty. The guard skipped 62 and cost time with and without Lithium.
   The corner GameTest checks an item arriving between half steps across two section boundaries
3. [x] Traced [piston movement](docs/experiments/pistons.md#block-contacts) after contact.
   Keep block effects even when a wall stops all movement
   - [x] Keep the [ground shortcut](docs/experiments/pistons.md#ground-reads) limited to airborne TNT.
         Skipping item reads saved no allocations and slowed both trials without Lithium
   - [x] Reuse [contact layers](docs/experiments/pistons.md#horizontal-contact-layers) on short horizontal pushes.
         All 628 destination checks repeated earlier work in the sample. Keep the sweep when clipping adds cells
4. [x] Reuse the [unit box on retraction](docs/experiments/pistons.md#sticky-piston-retraction). The probe saved
   160 B per pushed drop without Lithium and none with it. Keep both moves and their block effects
5. [x] Keep [slime acceleration](docs/experiments/pistons.md#slime-launches) before the face check. Reuse the
   section filter for drops and stream their single-axis horizontal collisions with Lithium
6. [x] Keep both [horizontal honey searches](docs/experiments/pistons.md#honey-blocks). A push can add a rider
   in the same half step. A combined empty check added a third search whenever a drop rode the block
7. [x] Skip [empty side branches](docs/experiments/pistons.md#connected-blocks) before reading the same air
   block twice. Keep the pushability checks and shared 12-block limit
   - [ ] Verify the gain under sustained farm load with and without Lithium. Compare empty side branches per
         tick and time in the resolver with the full cost of moving the blocks

Extend the piston GameTests as each case comes up

- [ ] Cover normal and sticky pistons, free and blocked pushes, both horizontal and vertical
- [ ] Cover slime and honey assemblies, flying machines, small farms and large stacks
- [ ] Cross chunk and section boundaries with items, mobs, players and TNT. Test with and without Lithium

### Chunk access across workloads

- [x] Compare [Minecraft, Lithium and C2ME](docs/experiments/worldgen.md#chunk-access) in the transformed server.
      Lithium and `getChunkNow` use separate caches. Keep ticket and status checks intact
- [x] Reuse the [branch center](docs/experiments/pistons.md#branch-center-reads) in both piston loops.
      The slime grid dropped from 105 to 93 block reads. Intersecting rows saved six, one during reordering
- [ ] Trace `getChunk` by caller, dimension, position and tick. Compare the requested status with the available
      status, ticket level and block/entity ticking state. Compare the
      [224,474 calls](docs/experiments/explosions.md#chunk-activation) with a non-TNT workload such as
      [structure loading](docs/experiments/worldgen.md)
- [ ] Count hits, ready misses, new requests and joins at the existing branches. Avoid a `getChunkNow` preflight.
      Follow C2ME's underlying status work across wrapper futures. Record ticket changes, disk reads and generation
- [ ] Split elapsed time into lookup, work on the server thread while waiting, parking and synchronization.
      Trace C2ME handoffs. Avoid double-counting nested tasks. Replay the activation and classify new waits
- [ ] Check for redundant requests at the caller before changing the lookup. Preserve required status,
      loading behavior and ticket lifetime. Compare ready and cold chunks separately

### TNT explosions

Investigate explosion performance after piston movement and chunk access

- [ ] First isolate the [13-charge regression](docs/experiments/explosions.md#small-tnt-waves).
      Separate entity lookup, visibility fallback and block work on the slow wave ticks.
      Neither the scan nor the drop cursor explained it. Keep the 10,000-charge repeat as a separate control
- [ ] [Visibility](docs/experiments/explosions.md#visibility-between-charges) - Count repeat `getChunkNow` calls
      from `emptySection` into `inspect` for one target. Keep geometry live across damage callbacks
- [ ] [Damage](docs/experiments/explosions.md#damage-and-knockback) - Check avoidable entity queries and processing.
      Compare damage, target order, knockback and resulting velocities
- [ ] [Drops](docs/experiments/explosions.md#block-drops) - Check overhead on small blasts with zero or one stack.
      Preserve drop order, counts and positions
- [ ] [Block rays](docs/experiments/explosions.md#block-rays-and-chunk-reads) - Trace the first ray into each
      missing chunk and compare Lithium's path with vanilla. Check block damage and the next random draw
- [ ] Match pre-blast positions and the activation tick. Record initial drop velocity separately from knockback
- [ ] Verify automatic pressure plate rearming in a block-ticking chunk without a manual reset
- [ ] For the next large burst, verify [Incendium](docs/experiments/explosions.md#incendium-command-limit)
      completes the functions after initialization with the fork installed. Include blacksmith TNT and special drops.
      Keep the command limit unchanged. Check the original 10,000 count only if the server logs can explain it

### Entity tracking

- [ ] Check when `mixin.entitytracking` can reuse the tracked section. Cover crossings on all axes and teleports
- [ ] Trace [VMP staging and player scans](docs/experiments/tracking.md) across the handoff at 200 ticks.
      Check iterator allocation under churn, entry lifetime, map writes, tracker replacement and player order

### Other open checks

- [ ] Check retained heap and movement queue growth before changing capacity
- [ ] Check water changes, chunk readiness, borders, pickup delay and item age in a long sorter. Count repeated
      reads and check merges, pickup order, hopper timing, observer pulses and lighting after reload
- [ ] Check air supply boxing, fluid clipping and [Naturalist](https://modrinth.com/mod/naturalist) name allocation
      only if they show up under load. Keep live settings, aliases, spawn filters, breathing and sync intact
- [ ] Count Incendium clock and score lookups across dimensions. Check re-hits, expiry, unloaded holders and reloads
- [ ] If the [long park](docs/experiments/worldgen.md#tick-start-intervals) recurs outside GC, trace wake-up latency
- [ ] Compare saved and new chunks with one to three C2ME workers. Separate generation, lighting and delivery.
      Count spawn lookup fallbacks with VMP and ModernFix. Verify template overrides across reloads
- [ ] Time player writes, flushes and backup rotation separately. Test interrupted saves and recovery per filesystem.
      Revisit compression only if the worker can meet deadlines during generation
- [ ] Check parallel dimension costs under split load and a single farm. Verify transfers and save ownership.
      Retest Fabrolia only with compatible dependencies, real clients and a saturated workload
- [ ] Count identical broadcasts after client transforms. Check Polymer, packet order and protocol state.
      Compare XMMP traffic, ACKs, compression CPU and fair delivery during dimension changes
- [ ] Repeat the [full-pack sprint](docs/benchmarks/full-pack.md) after tick path changes. Run the separate
      [server mod comparison](docs/benchmarks/server-mods.md) capped and uncapped once approved

## Build a repeatable stress test

- [ ] Combine a structure boundary and a sorter. Check piece hits, spawn lists, item flow and inventories
- [ ] Run the [Piglin Donjon](docs/benchmarks/piglin-donjon.md) with C2ME and the full pack on approach and loaded.
      Cross 0 or 400 mobs with 0 or 64 hoppers. Reset only test mobs so drops survive
- [ ] Count lookups, candidates and chunk waits. Match slow ticks to events. Keep timing thresholds out of GameTests
- [ ] Compare sorting and bit arithmetic with the [existing search](docs/experiments/worldgen.md#structure-piece-order)

## Review and finish

- [ ] Run the stress test and [project checks](docs/development.md#run-the-project-checks)
- [ ] Check that the docs match the shipped behavior and list any remaining issues here
