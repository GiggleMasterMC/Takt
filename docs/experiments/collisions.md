# Collisions

[Documentation index](../README.md) · [Item transport](item-transport.md)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

## Block contacts in the full pack

With five Carpet players in the [full pack](../benchmarks/mod-versions.md#full-pack), `mixin.blockcontacts`
raised TPS 4.1% in A/B and lowered it 1.9% in B/A. Samples from the 25 slowest ticks outside GC per run
showed no block traversal. Shifting the husk check also changed [combat timing](server-workloads.md#combat-timing),
so the cause of the 40-tick peak remains unclear. Takt retains the mixin

## Direct block visits

When a move can't hit an intermediate block, Takt visits only destination cells outside the starting box.
Direct geometry beat an eight-cell bit mask. Sharing the endpoint loop saved memory but raised CPU

With 2,304 moving drops, the separate path cut allocation from 11.85 to 10.52 MB/tick with little change
in water p99. The [flock repeats](#combined-changes) varied by launch order

## Moving contact sets

Takt uses a two-entry `LongOpenHashSet` for fallback sweeps under half a block tall that span at most two cells.
A compact set saved memory but slowed mixed player sweeps by 13% and raised flock p95. `LongArraySet` saved
memory in isolation but increased server allocation in the pack for reasons still unclear

## Combined changes

The smaller [movement queue](entity-movement.md#movement-queue) retains less memory. With moving drops, the
contact set alone cut allocation from 10.31 to 9.73 MB/tick. Adding the smaller queue saved nothing further.
GC overlapped most ticks at p99. With 320 chickens, the CPU result depended on launch order

## Voxel boundaries

Takt retains the `VoxelCrossing` guard. An early exit for horizontal moves of at least one block sped up long
moves but slowed short moves in all four JVMs

At a finite corner, an undefined first-face time becomes zero. How often this happens in play is unknown

## Single-box fluid collision

A boolean clip check cut crossing time from 12.16 to 6.95 ns and eliminated 64 B per call. It remains a
prototype because `collidedWithFluid` accounted for only 9 of 482 execution samples in vanilla water

## Ichor chunk reads

Takt uses regular chunk reads. Direct reads of ready chunks slightly improved slow ticks in the full pack's
[mixed workloads](server-workloads.md#mixed-workloads) but raised CPU and allocation
