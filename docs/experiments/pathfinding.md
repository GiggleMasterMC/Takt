# Pathfinding

[Documentation index](../README.md)

## Ground pathfinding in the modpack

Keep ground searches on the server thread. Moving A* to a worker would cost time to copy terrain and check whether
the mob can still follow the result. The three pens with 72 zombies and three moving villagers showed little sustained
search cost with C2ME and Lithium

In 480 ticks with fixed gates, 134 searches took 0.64 ms per tick at p99. With a passage changing every 40 ticks,
203 searches took 0.90 ms at p99. Building the search region took 0.05 and 0.06 ms per tick at p99. The windows had
different warmup and GC activity, so their overall tick times tell us little about the cost of changing the gates

## Shared routes between zombies

Keep Minecraft's reuse of each mob's unfinished path while its target matches. Across 223 searches in the
[full pack](../benchmarks/mod-versions.md#full-pack), no two zombies matched on start block, target, range, reach and
search budget. None took identical routes to the same target

Each of three Nether pens held 24 zombies chasing a villager that switched sides every 60 ticks. We counted a match
when another mob followed four consecutive nodes in the same order to the same target. The two matches in 96 searches
with fixed gates came 289 and 354 ticks apart. With a passage changing every 40 ticks, none of 127 searches matched.
A cache shared across mobs had no work to skip even before checking for terrain changes

## Nether roof gold farm

Keep the retries. Below the entrances, three zombified piglins repeated the same one-node paths every 20 ticks.
The 34 repeats cost 1.62 ms across 480 ticks, at most 0.0034 ms per tick saved. A repeat had to match the mob,
start block, target entity and block, search settings and ordered nodes

The farm had four platforms, 30 minecarts and a stationary Carpet player. With natural spawning off, hitting mobs at
73 saved outer positions triggered no searches in 600 ticks. At the entrances all 12 piglins targeted the player
after a hit. Four survived the run. All 57 searches missed the target, but the 14 at the entrances still gave the
mobs several steps. None of those 14 repeated

## First searches at the entrances

Keep the current search budget. The player stood above the minecarts and reach was zero, so A* needed the exact
target block. For a partial path, `Target.updateBest` keeps the closest node seen. An unexplored neighbour can still
improve that endpoint

Six distinct searches took 23.86 ms in one tick. A repeat matched the first 12 paths and put the same six searches
on one tick. With counters, `NodeEvaluator.getNeighbors` took 19.07 of 22.97 ms (83%). JFR showed floor, collision
and path type checks through Lithium. The counters add overhead

Five searches emptied their queues. One reached the 560-node limit before the next pop with 33 nodes left. The six
searches expanded 3,213 nodes, 2,924 after finding their eventual endpoints. Stopping at 64 expansions would lose
three endpoints. A cap of 100 would keep all six but miss an endpoint first seen at expansion 101 on the next tick
