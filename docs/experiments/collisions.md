# Collisions

[Documentation index](../README.md) · [Item transport](item-transport.md)

## Block contacts in the full pack

Keep `mixin.blockcontacts`. Five Carpet players in the [full pack](../benchmarks/mod-versions.md#full-pack) completed
the same work in both orders over 2,400 measured ticks after 7,200 warm-up ticks. Each walker reached 27 waypoints,
the fighter killed 57 husks and the farmer and builder each completed 240 actions. TPS rose 4.1% in A/B and fell
1.9% in B/A. None of the samples from the 25 slowest ticks outside GC per run included block traversal

Of those 100 ticks, 94 fell on one phase per run in a 40-tick cycle. Shifting the husk check dispersed the peak but
cut kills from 56 to 2 and from 60 to 15. Even with a fresh sword and the target still in reach, the change in
[combat timing](server-workloads.md#combat-timing) prevents attributing the peak to the timer alone

## Direct block visits

Walk both endpoint boxes directly. This saved 48 B/call and cut item sweeps from 102.27 to 84.54 ns and player
sweeps from 255.49 to 239.02 ns across three JVMs. GameTests cover 2,056 vanilla traces and water and lava visit order

When no intermediate block can be hit, skip the sweep and exclude starting cells from the destination visit.
Both direct geometry and an eight-cell bit mask matched the reference traces and 160,000 generated traces,
including steps and early exits. Geometry took 45.36 ns per water-like item sweep against 67.36 ns for the mask.
The mask also raised player sweep time from 150.96 to 165.79 ns. Sharing the endpoint loop saved 1.41 MB/tick
in water but raised CPU from 15.12 to 16.31 ms/tick with slightly different pass counts

Keep the separate direct path. With 2,304 moving drops and 110,592 passes per run, process allocation fell in
every pair, from 11.85 to 10.52 MB/tick overall. Water p99 barely changed. With 320 chickens, one direct run hit
27.18 ms at p99 with host CPU near 91% and JVM CPU under 2%. The [flock repeats](#combined-changes) varied by order

## Moving contact sets

Keep the two-entry `LongOpenHashSet` for fallback sweeps under half a block tall spanning at most two cells.
In water, 261,943 moves took the direct path. All 153,779 fallback sets held two cells. Resting drops used none.
Tests cover visit order, steps and cancellation across signed chunk borders and the zero packed position

Broader shortcuts saved memory at a cost elsewhere

- A compact set saved 128 B per item call in isolation but slowed mixed player sweeps by 13%. In the full pack,
  61,632 passes per run matched. Water p99 fell from 20.51 to 14.14 ms, but flock p95 rose from 3.64 to 4.20 ms.
  A height guard alone still raised p99 in water and p95 in the flock. In vanilla both variants raised water p99
  and GC time despite matching 55,296 passes
- `LongArraySet` cut isolated allocation from 104 to 56 B. In the pack, server allocation in water ranged from
  10.85 to 10.87 MB/tick with the hash set and 11.02 to 11.09 MB/tick with the array. The increase remains
  unexplained. Tick times varied widely between launches. The honey sorter always sent all seven items to the receiver

## Combined changes

The smaller [movement queue](entity-movement.md#movement-queue) saves retained memory. The contact set saves
temporary allocation only on fallback. With direct geometry in all runs, 2,304 moving drops and 110,592 passes,
both changes together cut process allocation from 10.31 to 9.75 MB/tick. The contact set alone used 9.73 MB/tick.
GC overlapped most ticks at the p99 rank. At rest the combination cut CPU with similar allocation

Both short combined runs used more CPU with 320 chickens, but host load varied and JFR rarely sampled the changed
methods. With 720 warm-up ticks and 600 measured ticks before the first possible egg, all chickens remained.
Median server CPU fell from 3.15 to 2.99 ms/tick. The lead switched by launch order, leaving the CPU effect open

## Voxel boundaries

Keep the current `VoxelCrossing` guard. An early rejection for horizontal moves of at least one block matched
8,192 inputs per case, including both sides of the boundary. It sped up long moves but slowed short moves in all
four JVMs. Short moves took 9.18 to 9.44 ns per call against 7.97 to 8.77 ns with the current guard

At a finite corner, an undefined first-face time becomes zero. Ordinary finite times and non-crossing axes stay
unchanged. GameTests check these values and vanilla visit order. Frequency in normal play is unknown

## Single-box fluid collision

Keep the boolean clip check as a prototype. It matched vanilla on 423,328 cases, including extreme coordinates,
degenerate boxes and epsilon boundaries. A crossing fell from 12.16 to 6.95 ns and from 64 to 0 B per call.
In vanilla water, `collidedWithFluid` accounted for only 9 of 482 execution samples and 34 of 5,597 MiB of
sampled allocation weight. The dry trace showed no item allocation here

## Ichor chunk reads

Keep the regular reads. Reusing a chunk saved 5 to 11 ns across two dry voxels with both paths allocating 72 B
per call. Fluid, cauldron and chunk-edge GameTests passed. Direct reads of ready chunks slightly improved tick
tails in the [mixed workloads](server-workloads.md#mixed-workloads) with the full pack but raised CPU and allocation
