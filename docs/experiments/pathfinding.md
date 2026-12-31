# Pathfinding

[Documentation index](../README.md)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

## Ground pathfinding in the modpack

With 72 zombies chasing three villagers, ground searches cost 0.64 ms/tick at p99 with fixed gates
and 0.90 ms with changing gates. Searches stay on the server thread. A worker would also have to
copy terrain and check whether the route still works

## Shared routes between zombies

Across 223 [full-pack](../benchmarks/mod-versions.md#full-pack) searches, no two zombies took the same
route to a target. Even four consecutive shared nodes appeared only twice, hundreds of ticks apart.
Minecraft already reuses each mob's unfinished path while its target stays the same

## Nether roof gold farm

Three piglins below the entrances repeated one-node paths. Skipping every repeat would save at most
0.0034 ms/tick. Searches at the entrances never repeated

## First searches at the entrances

Six searches took 23.86 ms in one tick. With counters, neighbor checks accounted for 83% of search time.
Limiting the search to 100 nodes would have missed a better endpoint at expansion 101
