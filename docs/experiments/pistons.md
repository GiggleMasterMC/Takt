# Piston movement

[Experiments](../README.md#experiments) | [Block contacts](collisions.md)

A moving piston finds nearby entities, tests each against the parts of its shape and moves the ones it touches.
The head, slime and honey tests cover different push behavior. The large stacks below use primed TNT.
Only airborne TNT skips ground reads. Dropped items also use the section filter and the Lithium list shortcut

In a 30-second Spark profile with stacked TNT, `moveCollidedEntities` appeared in 54.3% of server thread
samples. Through this caller, `Entity.move` accounted for 31.4% and `applyEffectsFromBlocks` for 15.7%.
These samples include nested calls. Smaller farms can have a different split

## Piston sweep geometry

Keep Minecraft's part loop. Lithium 0.26.6 reuses moving shapes. Minecraft still offsets each part and computes
its swept box for each target. The head has a plate and a rod. Both can matter, but the loop stops as soon as
one part gives the full push. Lithium's single-cuboid shortcut doesn't apply to this head

### Small farm pushes

On Minecraft 26.3, `moveCollidedEntities` returns before `toAabbs()` when the entity search is empty.
Otherwise it splits the shape once per half step. Lithium's moving shape mixin shortcuts the union in
`getCollisionShape`. The transformed push loop still calls `moveByPositionAndProgress` and
`PistonMath.getMovementArea` inside the part loop. A single Lithium cuboid returns a list with its bounds

We recorded both half steps of eastward pushes. Counts matched with and without Lithium on each step.
The search box is excluded. The drops and chickens started 0.08 blocks above the floor, spaced 0.13 apart
along X in rows of four. All targets moved

| Moved block | Targets    | Part sweeps | Distinct boxes |
| ----------- | ---------- | ----------: | -------------: |
| Head        | 1 drop     |           1 |              1 |
| Head        | 8 drops    |          14 |              2 |
| Head        | 4 chickens |           7 |              2 |
| Stone       | 8 drops    |           8 |              1 |
| Slime       | 8 drops    |           8 |              1 |
| Honey       | 8 drops    |           8 |              1 |

We replayed the captured target boxes and checked the ordered sweeps and push distances against Minecraft.
The table gives median ns per head step with eight drops. Each variant warmed up for 14,400 calls per input,
then rotated through nine batches of 2,500. Timings include shape splitting and exclude search and movement

| Lithium | Half step | Original | Reuse first sweep | Original B/step |
| ------- | --------: | -------: | ----------------: | --------------: |
| Off     |         1 |      243 |               265 |             232 |
| Off     |         2 |      421 |               464 |             232 |
| On      |         1 |      297 |               350 |             304 |
| On      |         2 |      370 |               427 |             304 |

Reusing the first sweep with a progress check saved no bytes and lost time in all four cases.
C2 compiled both loops. Feeding the original loop the parts directly brought allocation down to 0 B
and took 59 to 106 ns. Only revisit shape splitting if it shows up in a real farm profile.
The GameTests cover a drop touched only by the rod and a callback that finishes the piston before the
second drop. Reusing the old plate would push that drop too

### Stacked TNT

We pushed 3,000 TNT east over obsidian for two ticks. The counts exclude the outer entity search box.
Only two swept boxes were distinct per tick. The prototype prepared them once and rebuilt them if a target
callback changed the piston. Single targets and shapes with more than two parts kept the original loop

| Path | Part sweeps | Prepared | Fresh JVM ms | Prepared ms |
| ---- | ----------: | -------: | -----------: | ----------: |
| Free |      10,500 |        4 |         6.50 |        8.05 |
| Stop |       9,000 |        4 |         6.55 |        7.69 |

Counts held with and without Lithium. Timings cover the full method with Lithium, medians of the last five
of ten rounds per JVM. Ordered target and state hashes also matched with slime, honey and small TNT stacks.
Without Lithium we checked counts and behavior only

HotSpot C2 eliminated both temporary boxes and the iterator in the original loop. In a separate alternating
run it compiled the original after about 20 pushes and the prototype after about 38. Replaying only the
geometry on identical target lists gave these medians in µs per 3,000 targets

| Loop                | Tick 1 | Tick 2 |
| ------------------- | -----: | -----: |
| Minecraft           |  29.84 |  45.52 |
| Prepared boxes      |  29.37 |  44.56 |
| Without state guard |  29.97 |  44.17 |
| Extending east only |  16.69 |  20.15 |

The guard handles a piston finishing during a callback. Even the specialized loop saved under 0.04 ms per
push. In the last 16 real pushes, moving targets took 5.86 of 6.54 ms in Minecraft and 5.71 of 6.32 ms with
prepared boxes. Over the last eight, totals were 6.21 and 6.32 ms. All 55 pushes after startup matched

## Empty piston searches

Keep the original `moveCollidedEntities` lookup. On Minecraft 26.3 the section search reaches two blocks
past each horizontal face and four below the box. A drop in a neighboring section can reach into the sweep.
`Level.getEntities` also checks dragon parts separately. Vanilla walks the sorted section IDs for each X.
Lithium 0.26.6 injects `forEachInBox` before that walk and checks section keys directly for small boxes

We recorded both half steps of 64 eastward heads in an 8 by 8 grid, two blocks apart around a chunk corner.
Drops stayed fixed during capture. The prototype returned an empty list only when every section in the
expanded range was absent or empty and the level had no dragon parts. Otherwise it ran the original query

Each row covers 128 calls. Empty results and skips matched across both setups. Times are median ns per query,
original / guarded, over nine alternating batches of 120 replays after warm-up. Ordered entity IDs matched

| Layout                      | Empty | Skipped | Without Lithium |  With Lithium |
| --------------------------- | ----: | ------: | --------------: | ------------: |
| Clear sections              |   128 |     128 |     16.4 / 14.5 |   26.2 / 19.8 |
| One drop at the chunk edge  |   126 |      62 |     38.1 / 42.4 |   32.0 / 39.5 |
| Four drops outside the grid |   128 |       0 |     58.0 / 73.5 |   50.0 / 63.6 |
| One drop per head           |     0 |       0 |   199.5 / 204.0 | 134.0 / 147.9 |

Clear sections saved 48 B per call without Lithium and 88 B with it in the replay. A single nearby drop
already made the second check cost more than it saved. The GameTest lets an item enter across the Y and Z
boundaries between half steps and checks that a second drop just outside the sweep stays put

## Block contacts

A stationary target can still touch the moving piston and fire. Of 1,200 pushes against a stop, 300 left
the TNT in place. All 300 touched the piston. Keep stationary checks, fall callbacks and removal checks

For short single-axis moves we can walk the endpoint directly when the swept corner stays in its cell.
This covered 4,500 of 6,000 moves per push. We matched Minecraft's order, steps and cancellation in all
223,223 eligible sweeps. In one pair with fire, contact allocations fell from 8.08 to 4.84 MB free
and from 5.89 to 2.68 MB at a stop. The second pair also allocated less. The JVM was still warming up

Lithium narrows the collision search separately. In a nested trace, resolving collisions took 2.31 ms.
Walking blocks for contact effects took another 1.50 ms. Per-call timers add overhead

When the box starts inside one cell and travels less than a block on one axis, only the adjacent cell
can be new. Visit it at step 1. Use the general sweep for uncertain edges and clipping adjustments.
This works with and without Lithium. It skipped 1,000 of 1,500 general sweeps per free push and matched
120,704 eligible moves. The stop control also sped up, so the short run can't establish a total time gain

### Horizontal contact layers

Minecraft 26.3 filters duplicate contacts in `BlockGetter` before calling the visitor. The final pass still
checks the set for every destination cell. Lithium 0.26.6 changes collision resolution and effect collection.
The exported `forEachBlockIntersectedBetween` still uses Takt's traversal

We recorded both half steps of an eastward piston head with 64 drops, primed TNT or zombies per half step.
Of 384 moves, 146 used the general sweep (10 drops, 8 TNT, 128 zombies). All 628 destination lookups found
an existing key. The start covered 424 cells and the sweep added the other 204

For short horizontal pushes, walk the adjacent column directly when clipping preserves the contact layers.
This also covers narrow mobs up to two blocks tall. Keep the sweep near uncertain edges. Clamping the lower
corner can push the opposite face into another row above both columns

| Contact replay | Before ns | After ns | Before B | After B |
| -------------- | --------: | -------: | -------: | ------: |
| Takt           |     123.4 |     93.0 |    237.6 |    94.5 |
| With Lithium   |      96.6 |     61.1 |    237.6 |    94.5 |

Medians per move from nine alternating pairs after nine warm-up pairs, 83 replays per batch in one JVM per
setup. All 384 moves took the direct path and kept the same 1,520 ordered contacts. Another 220,000 generated
cases per setup matched the reference traversal, including early exits and world edges. Timings cover contact
traversal only

## Ground reads

Airborne TNT doesn't use the ground state during a clear horizontal push. Keep the lookup on collision
or landing and always read the speed factor. With 3,000 TNT this skipped all 6,000 reads on the free
path and 3,000 at the wall. Both pairs saved 24 bytes per skipped lookup. Move time varied in both
directions. GameTests cover soul sand and the obsidian stop

Keep the shortcut off for dropped items. In Minecraft 26.3, `Entity.move` passes the ground state to
`checkFallDamage` and collision response. A subclass can read it even during a free push. Lithium 0.26.6
changes collision resolution but leaves that lookup and the two reads in `getBlockSpeedFactor` intact

We pushed 1,500 drops horizontally over soul sand per batch. Skipping the first lookup saved 1,500 reads
on free pushes and none against obsidian. All 3,000 speed reads remained. Position, velocity, collision flags
and fall distance matched. Allocations per move stayed flat in each pair

| Free push (ns/move) | Without Lithium | With Lithium |
| ------------------- | --------------: | -----------: |
| Original hook       |   1,225 / 1,301 |    599 / 507 |
| Direct arguments    |       900 / 968 |    402 / 408 |

Each cell compares normal / skipped item reads. The first run used 11 alternating pairs after 20 warm-up pairs.
The second used 21 after 32, passed the move arguments directly and cleared movement records between pushes.
Compare medians within each pair. The first Lithium gain disappeared on the second setup. The unchanged wall
control also varied, from 1,264 to 1,431 ns without Lithium in the first run

## Sticky piston retraction

On retraction, Minecraft checks the entity's new position after the head pushes it. Only the source piston
can push it back out of the base. In a sweep of ten starting positions, the first half step hit five drops
and pushed four back out. Both moves run block effects. The GameTests check their order, a drop that stays
clear, a push clipped by the base and a stone block pulled by the sticky piston

Lithium 0.26.6 precomputes the combined base and head shapes in `getCollisionShape`. The transformed
`fixEntityWithinPistonBase` still calls `Shapes.block().bounds()` for each target. Takt supplies the immutable
unit box there. Minecraft offsets it to the base and checks the intersection as usual. Replacing the second
distance calculation with a clamp saved no additional bytes

We replayed `moveCollidedEntities` with eight drops per half step, resetting positions and piston deltas
before each call. The probe switched only the unit box lookup. Ordered hashes of positions, X piston deltas
and horizontal collision flags matched. Medians in µs per call across 11 alternating pairs of 320 calls
after 40 warm-up pairs

| Lithium | Half step | Original | Unit box | Bytes saved |
| ------- | --------: | -------: | -------: | ----------: |
| Off     |         1 |    24.91 |    22.63 |       1,280 |
| Off     |         2 |    33.65 |    31.23 |       1,280 |
| On      |         1 |    15.76 |    15.80 |           0 |
| On      |         2 |    30.75 |    28.37 |           0 |

Batch times overlapped in all four pairs. Keep the allocation saving without Lithium. The short replay
doesn't establish a throughput gain

## Slime launches

Minecraft sets the velocity along the push axis before testing the swept face. A drop behind that face can
gain speed without moving. Keep the launch, the simulation check and the push reaction in their original order.
The GameTests also cover a wall, two overlapping drops and a solid item subclass that ignores the launch

The work we could skip came after the launch. Without Lithium, each moving drop searched the section again.
Use the existing TNT filter for ordinary drops too. Lithium 0.26.6 already selects possible blockers in
`WorldHelper.getEntitiesForCollision`. Its transformed movement loop still builds a lazy list. Takt can
use the sweeper directly for these horizontal pushes. Both shortcuts also apply outside piston movement

We replayed the second half step of an eastward slime push with stationary drops in two rows. Each row
compares the original TNT-only shortcut with the same shortcut enabled for drops. Times cover
`moveCollidedEntities` in µs per half step. We reset positions, speeds and piston deltas before each call.
Ordered hashes of those values and horizontal collision flags matched

| Lithium | Drops | Free before / after | Wall before / after | B saved per drop (free / wall) |
| ------- | ----: | ------------------: | ------------------: | -----------------------------: |
| Off     |     8 |       14.49 / 13.37 |       15.00 / 17.27 |                        48 / 48 |
| Off     |   128 |     314.83 / 183.09 |     336.59 / 206.61 |                        48 / 48 |
| On      |     8 |       15.39 / 11.97 |         9.26 / 7.58 |                      168 / 112 |
| On      |   128 |     132.14 / 115.81 |     126.90 / 126.43 |                      168 / 112 |

Medians cover nine alternating pairs after 16 warm-up pairs, with 1,024 drops per batch. The slower wall
result with eight drops reversed in a short repeat without Lithium (11.78 to 10.84 µs, 24 warm-up pairs,
2,048 drops per batch, opposite starting order). The allocation saving held. Small pushes need a longer
run before drawing conclusions about speed

## Honey blocks

Horizontal honey searches twice per half step. `moveCollidedEntities` pushes the front, then
`moveStuckEntities` looks for riders on top. Vertical movement skips the second search. Lithium 0.26.6
speeds up small section scans and reuses piston shapes. Both searches remain in the transformed code

A push callback can move a new rider onto the surface before the second search. Reusing the first list
would miss it. The GameTests cover that case on retraction, a supported overhang, the inclusive center
boundary, airborne drops, ignored push reactions and an upward push

We tried searching both regions together first and skipping both calls if the box was empty. These are
median ns per eastward half step across nine alternating pairs after 16 warm-up pairs

| Drops        | Without Lithium, before / after | With Lithium, before / after |
| ------------ | ------------------------------: | ---------------------------: |
| None         |                        200 / 56 |                     110 / 58 |
| One airborne |                       163 / 218 |                    190 / 289 |
| One riding   |                     2480 / 2553 |                  1920 / 2017 |
| Eight riding |                   18957 / 15825 |                11639 / 12850 |

The check skipped both calls in all 36,000 empty steps per configuration. An occupied box took three
searches and added 256 B per step without Lithium or 232 B with it. Keep the two original searches

Reusing the local surface box saved 64 B against a hook that always built a fresh box. The unmodified
empty step already allocated the same 392 B without Lithium and 376 B with it. We dropped the hook

## Connected blocks

Minecraft 26.3 resolves an extension before scheduling the block event and again when moving the blocks.
The world can change between those calls. Keep both checks. Within one call, `addBranchingBlocks` reads
each side neighbor of a slime or honey block. For air, `addBlockLine` would read the same position again
and immediately return success. Takt skips that branch at the first read

Lithium 0.26.6 reuses the direction array in this loop. The transformed resolver still calls the attachment
check and `addBlockLine`. Takt leaves both in place for non-air neighbors. Minecraft handles push reactions,
the world border, block entities, line ordering and the shared push limit

Median ns per eastward resolution, including construction and hashing the ordered push and destroy lists.
Each pair shows the guard off / on. Skips count second reads avoided per resolution

| Layout         | Skips | Without Lithium | With Lithium |
| -------------- | ----: | --------------: | -----------: |
| Stone          |     0 |       157 / 168 |    114 / 108 |
| Slime          |     4 |       435 / 296 |    212 / 181 |
| Slime, no air  |     0 |       562 / 532 |    293 / 295 |
| 12 honey, line |    48 |     2702 / 1944 |  2886 / 2108 |
| 4 x 3 slime    |    32 |     4651 / 2929 |  2186 / 1751 |

We alternated 11 pairs after 18 warm-up pairs in each JVM. Batches ran 4,096 resolutions for small layouts
and 1,024 for the two large ones. Ordered lists matched and median bytes allocated stayed flat. Stone never
reaches the hook. The two controls show how much short timings can vary

GameTests check the order of three honey rows, breaking a torch at the limit, refusing a thirteenth block
and recovering when it becomes cave air. Obsidian stops a row from the front but stays behind on the side.
Retracting slime pulls the attached stones and leaves adjacent honey in place

## Branch center reads

The main loop in `resolve` and the reorder loop in `addBlockLine` both read the center for `isSticky`.
Each loop writes that argument to the resolver before the test. On a match, `addBranchingBlocks` takes
the state and clears the slot before visiting neighbors. The next test overwrites any unused value.
The backward search in `addBlockLine` stays untouched. Lithium still supplies the direction array

We counted resolver calls to `Level.getBlockState` separately with Lithium 0.26.6. Each avoided call
would request a full chunk that was already loaded. The timing probe kept both hooks installed and
toggled the state transfer. Times are median ns per resolution before / after, including construction
and hashing both ordered lists

| Layout            |    Reads | Without Lithium | With Lithium |
| ----------------- | -------: | --------------: | -----------: |
| Stone             |    4 / 4 |       108 / 105 |      84 / 79 |
| Slime             |   10 / 9 |       240 / 214 |    155 / 147 |
| 12 honey, line    |  87 / 75 |     1750 / 1608 |  1213 / 1116 |
| 4 x 3 slime       | 105 / 93 |     2304 / 2217 |  1712 / 1641 |
| Intersecting rows |  62 / 56 |     1448 / 1381 |  1124 / 1081 |

We alternated 13 pairs after 20 warm-up pairs per JVM, with 8,192 resolutions per small batch and 1,536
for the last three layouts. The line improved in 13 and 12 pairs, the grid in 10 and 12. Stone skipped
no reads. The short comparison covers the resolver only

Wrapping the sticky test added 96 B on intersecting rows in both builds. Capturing its argument instead
restored the original 1,632 B without Lithium and 1,320 B with it. Ordered hashes matched. One of the
six saved reads came from reordering. GameTests check that row order and switch the same resolver from
slime to honey between pulls

## Sustained farm load

The [piston farm](../benchmarks/README.md#piston-farm) moves 16 rows of 11 blocks in the full pack.
A disables `mixin.pistonmovement` and B enables it. Each row below is a fresh JVM with 7,200 warm-up ticks
and 2,400 measured ticks. The second group removes only Lithium. All eight runs checked every lane after
1,920 pushes and 1,920 returns. Each recorded 11,400 resolutions, 3,840 moves and 159,600 air neighbors
(66.5 per tick). The air count measures opportunities to skip a second read

Resolve and move are cumulative ms. The two timers overlap. CPU (µs) and allocated bytes are per server tick.
Tick percentiles and maxima are in ms

| Lithium | Run | Resolve |   Move |  TPS | CPU |   Bytes |   p95 |   p99 |    Max |
| ------- | --- | ------: | -----: | ---: | --: | ------: | ----: | ----: | -----: |
| On      | A1  |   19.86 |  99.13 | 2574 | 254 | 176,912 | 0.955 | 1.295 |  7.894 |
| On      | B1  |   24.55 | 157.16 | 1629 | 475 | 180,906 | 1.256 | 2.150 | 62.994 |
| On      | B2  |   17.07 |  69.32 | 2700 | 299 | 212,898 | 0.751 | 0.896 | 42.742 |
| On      | A2  |   17.83 |  67.21 | 2497 | 345 | 182,436 | 0.792 | 0.931 |  7.429 |
| Off     | A1  |   24.56 | 107.65 | 2779 | 293 | 182,099 | 0.816 | 1.140 | 30.206 |
| Off     | B1  |   18.83 | 104.12 | 2856 | 293 | 187,151 | 0.816 | 1.025 | 28.881 |
| Off     | B2  |   18.80 |  71.76 | 2712 | 293 | 190,690 | 0.804 | 0.941 | 29.608 |
| Off     | A2  |   23.16 |  74.94 | 2825 | 299 | 195,105 | 0.837 | 0.943 | 14.901 |

Without Lithium the resolver saved 23% and 19% across the two orders. The full move saved 3% and 4%.
TPS changed direction. With Lithium the resolver lost 4.69 ms in A/B and saved 0.76 ms in B/A.
Both B maxima fell on the pull tick. Median pull ticks went from 0.987 to 1.364 ms and from 0.830 to 0.789 ms.
The aggregate timers cannot attribute either spike to a specific call. This comparison toggled the entire
movement feature, including changes outside the resolver

GameTests cover blocked and released horizontal and vertical strokes, a slime and honey flying machine that
runs to an obsidian stop after one pulse, and a mixed stack crossing a chunk edge on the second half step

### Resolver only

We removed only `PistonStructureResolverMixin` from A's registration. B used the normal build.
Both kept Lithium, the other movement hooks and the same full pack. Each fresh JVM ran 7,200 warm-up
and 2,400 measured ticks with JFR. All four passed the same 1,920 pushes and 1,920 returns

CPU and allocations are per server tick. Pull and resolve are medians over 120 pull ticks.
Resolve covers all 16 rows on that tick. The last column shows how much of the worst tick overlapped GC

| Run | CPU µs |   Bytes | Pull ms | Resolve µs | p99 ms | Max ms | GC ms |
| --- | -----: | ------: | ------: | ---------: | -----: | -----: | ----: |
| A1  |    378 | 179,015 |   1.047 |       41.9 |  1.198 |  49.72 | 39.92 |
| B1  |    384 | 183,607 |   0.942 |       34.5 |  1.107 |  51.40 | 43.44 |
| B2  |    391 | 183,655 |   0.993 |       37.8 |  1.304 |   1.91 |  0.00 |
| A2  |    306 | 172,364 |   0.818 |       39.9 |  1.195 |  48.95 | 47.72 |

Median resolution time fell in both pairs. Whole pull ticks went in opposite directions and server CPU
rose in both. The two slowest pulls happened in A. The resolver took 47 and 38 µs on those ticks

Four ticks exceeded 5 ms without a GC pause. On three (8.09, 7.99 and 7.62 ms), JFR caught Lithium's
`WorldBorderPositionListenerMulti.add` resizing a `WeakHashMap` twice and clearing stale entries once.
All three stacks came from `BoundTickingBlockEntity.startWorldBorderCaching` during block entity ticking.
`moveBlocks` took 0.25 to 0.35 ms on those ticks. Samples don't identify the block entity type or time
the whole registration. The 8.73 ms pull had no matching server sample

### Pending extensions

The [farm](../benchmarks/README.md#piston-farm) ran 79 resolutions per extension tick. Of the 63 calls
from `checkIfExtend`, 16 queued the first event for a lane and 15 repeated a pending event. Only one
matched the tail of the queue. The other 32 checks hit a moving piston and failed with an empty push list.
The 16 remaining resolutions came from `moveBlocks` when the events ran

Check the live `ServerLevel.blockEvents` set for the same position, piston, event type and facing before
constructing a resolver. On a miss, read the front block. For a moving piston, use Minecraft's pushability
and destruction rules to reject a blocked extension. This adds a front read on successful extensions.
`moveBlocks` still checks the current structure. The GameTests change the obstruction after queueing,
clear pending events and check that other piston types, directions and retractions don't suppress a push

We toggled just the two early exits in the full pack with Lithium. Each fresh JVM ran 7,200 warm-up
and 2,400 measured sprint ticks with JFR. All four runs matched on 1,920 pushes, 1,920 returns,
138,240 moving piston ticks and the per-tick order hashes

Each extension tick went from 79 resolutions to 32. Each pull still ran 16. Across 120 cycles that
removed 5,640 of 11,400 calls. Resolve and push are medians over extension ticks. Push includes the
whole tick. CPU and allocated bytes are per server tick

| Run | Resolve µs | Push ms | CPU µs |   Bytes |   TPS | p99 ms | Max ms |
| --- | ---------: | ------: | -----: | ------: | ----: | -----: | -----: |
| A1  |     108.30 |  0.7188 |    313 | 176,688 | 2,666 |  0.971 |  30.97 |
| B1  |      70.05 |  0.6816 |    332 | 175,751 | 2,554 |  0.888 |  43.52 |
| B2  |      74.90 |  0.6852 |    345 | 177,435 | 2,614 |  0.898 |   1.51 |
| A2  |     101.10 |  0.7666 |    358 | 184,187 | 2,478 |  0.973 |   1.34 |

With the checks enabled (B), median push ticks fell 5.2% and 10.6%. CPU and TPS changed direction.
Both B maxima were higher. A1 and B1 overlapped GC for 29.99 and 42.92 ms with no resolver calls.
B2 peaked on a pull with 0.95 ms in movement and 0.037 ms in resolution. A2 peaked between strokes

### Isolated pistons

[`piston-single`](../benchmarks/README.md#piston-farm) powers 16 sticky pistons four blocks apart.
Each pushes one concrete block. Both builds skip duplicate events. Only B reads the front block
before constructing the resolver. Each fresh JVM ran the full pack with Lithium and JFR for 7,200
warm-up and 2,400 measured uncapped ticks

Each piston hit its own moving head twice per push. B skipped all 3,840 failed resolutions.
Calls fell from 64 to 32 per extension tick and stayed at 16 per pull, or 9,600 to 5,760 per run.
All runs matched on 1,920 pushes, 1,920 returns, 23,040 moving piston ticks and every tick order hash

Check sums time in `checkIfExtend` across the 16 pistons. Push covers the whole extension tick.
Both columns show medians over 120 extensions. CPU and allocated bytes are per server tick.
The last three columns cover all measured ticks

| Run | Check µs | Push µs | CPU µs |   Bytes |   TPS | p99 ms | Max ms |
| --- | -------: | ------: | -----: | ------: | ----: | -----: | -----: |
| A1  |    42.90 |  499.60 |    280 | 102,419 | 2,763 |  0.805 |  67.15 |
| B1  |    37.70 |  444.55 |    247 | 104,291 | 3,379 |  0.608 |   1.26 |
| B2  |    40.85 |  460.10 |    241 | 102,726 | 3,273 |  0.666 |   1.05 |
| A2  |    17.45 |  400.80 |    228 | 100,876 | 3,639 |  0.565 |   1.74 |

With the read enabled, push ticks were 11.0% faster in A/B and 14.8% slower in B/A.
Even within A2 the median check time fell from 36.40 µs in the first 20 extensions to 16.95 µs
in the last 20 with the same call counts. A1's peak overlapped a 66.11 ms GC pause.
Keep the check for the [farm result](#pending-extensions). The isolated runs show fewer calls
but no consistent time saving or penalty

### Moving piston border listeners

Lithium 0.26.6 registers each new block entity ticker in a weak map to invalidate cached border checks.
The [farm](../benchmarks/README.md#piston-farm) registered 46,080 moving piston tickers for 138,240 calls
to `PistonMovingBlockEntity.tick`. No other block entity ticker registered during the measured interval

With `integration.lithium` and `mixin.pistonmovement` enabled, Takt skips cache initialization for exact
`PistonMovingBlockEntity` instances. Lithium then checks the live border and still checks chunk readiness.
The GameTest ticks a piston and a furnace across stationary, growing and shrinking borders. Only the furnace
registers with Lithium. Without Lithium, both tickers use Minecraft's border check

Only the border hook changed between A (off) and B (on). Each fresh full-pack JVM ran 7,200 warm-up and
2,400 measured sprint ticks with JFR. All four matched on per-tick piston order hashes, 138,240 piston ticks,
1,920 pushes and 1,920 returns. CPU and allocated bytes are per server tick

| Run | Listeners | CPU µs |   Bytes |   TPS | p99 ms | Max ms | GC overlap ms |
| --- | --------: | -----: | ------: | ----: | -----: | -----: | ------------: |
| A1  |    46,080 |    339 | 185,607 | 2,407 |  0.994 |  51.16 |         50.27 |
| B1  |         0 |    365 | 183,832 | 2,376 |  0.988 |  29.97 |         28.66 |
| B2  |         0 |    345 | 180,825 | 2,410 |  1.036 |  32.33 |         30.63 |
| A2  |    46,080 |    397 | 185,376 | 2,183 |  1.029 |  41.60 |         40.25 |

Allocations fell in both pairs. CPU, TPS and p99 changed direction. Each maximum overlapped a GC pause.
The only tick above 5 ms without a pause was an 8.28 ms pull in A2. JFR sampled `WeakHashMap.resize`
under `WorldBorderPositionListenerMulti.add` on that tick. The sample identifies the call, not its duration

## Lithium collision lists

For ordinary TNT and drops moving horizontally on one axis without stepping up, pass Lithium's sweeper directly to
`Shapes.collide`. Check pending entities, the world border and the final block in that order. Lithium held
back the final block on all 6,000 wall moves. Disabling either `integration.lithium` or `mixin.pistonmovement`
restores Lithium's loop

With 3,000 TNT, median allocation per two-tick push fell from 4.956 to 3.744 MB free and from 5.592 to
4.944 MB at the wall. Median collision time fell from 2.90 to 2.30 ms free and 2.89 to 2.87 ms at the wall.
GameTests cover a boat before a wall and two different collision faces

Without Lithium, using Guava's iterator overload in the collector or its caller increased allocation.
The free path grew from 3.924 MB to 4.212 or 4.596 MB. Entity lookup alone took 172.35 ms in the caller
probe. Keep Minecraft's block list

## TNT collision queries without Lithium

For TNT and drop collision queries, count exact `PrimedTnt` and `ItemEntity` instances together. Skip a section
containing only those classes. When they outnumber the rest, keep potential obstacles in section order
and check their current bounds and collision rules. At a tie or below, release the list and scan normally.
Subclasses stay eligible. Ordinary entity queries still see everything

Each comparison pushed 3,000 TNT for two ticks. Times are median ms over the last eight of twelve rounds.
The rows use different controls. Each compares a narrower filter with the next change

| Stack    | Change                       |    Free lookup |    Wall lookup |
| -------- | ---------------------------- | -------------: | -------------: |
| TNT only | Skip section                 | 213.21 to 0.31 | 227.21 to 0.34 |
| One drop | Filter TNT in mixed sections | 225.92 to 0.40 | 207.96 to 0.42 |
| 64 drops | Skip ordinary items too      |   2.92 to 0.30 |   2.35 to 0.32 |

One item used to bring back 17,994,000 TNT pair checks. The mixed filter removed them. Counting drops
as well skipped 384,000 item checks and avoided rebuilding the list when drops left and returned. Total
push time with 64 drops fell from 19.18 to 14.34 ms free and from 17.69 to 16.24 ms at the wall

All 26 ordered state hashes matched in each mixed comparison. Signed zero in the initial vertical speed
explained the cold TNT-only hash difference. Copying the inflated search box cost 1.2 MB per push, so
Takt marks it during inflation. GameTests cover boats changing sections, arrival order, returning drops
and solid subclasses of both TNT and items
