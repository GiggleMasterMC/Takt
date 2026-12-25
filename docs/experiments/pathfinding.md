# Pathfinding

[Documentation index](../README.md)

## Ground pathfinding in the modpack

Three pens held 72 zombies and three moving villager targets with C2ME and Lithium active. The 480-tick fixed-gate
window came first. The second window also opened and closed a passage every 40 ticks. The search accounted for 134 and
203 calls respectively. A* p99 was 0.64 and 0.90 ms per tick. The region constructor alone was 0.05 and 0.06 ms at tick
p99

Overall p99 was 4.94 and 4.31 MSPT. Process CPU was 21.00 and 8.89 ms/tick, with one 103 ms GC collection then zero.
Workload and warmup differed between windows. Keep pathfinding synchronous. Revisit if sustained search time can cover
snapshot creation and stale path handling

## Shared routes between zombies

We repeated the three-pen setup in the Nether with the [full pack](../benchmarks/mod-versions.md#full-pack).
Each pen held 24 zombies and one villager. After 220 warm-up ticks we ran one 960-tick sprint. The villagers
switched sides every 60 ticks. In the second half one passage opened or closed every 40 ticks

The probe timed each `PathFinder.findPath` call and recorded its nodes after the search. A shared segment
means four consecutive nodes in the same order on two different mobs' routes to the same target. We counted
each later search once, even if it shared several segments

| 480 ticks | Searches | Reached | Total ms | Median µs | Shared segments |
| --------- | -------: | ------: | -------: | --------: | --------------: |
| Fixed     |       96 |      55 |    52.81 |     288.3 |               2 |
| Changing  |      127 |      82 |    41.20 |      87.6 |               0 |

The two matches were 289 and 354 ticks apart. No two mobs shared a segment within the same 40-tick window.
Across all 223 searches, no two mobs returned identical routes to the same target or matched on start block,
target, range, reach and search budget

Keep the existing navigation. Minecraft already reuses each mob's unfinished path when the target still matches.
The trace found no duplicate searches across mobs to skip, even before checking terrain changes and mob state

## Nether roof gold farm

We used a local copy of the four platforms and 30 minecarts with the full pack and a stationary Carpet player.
Natural spawning was off. At 73 saved spawn positions on the outer platforms, a direct hit from the player
triggered no `PathFinder.findPath` calls over 600 ticks. We then tested the entrances directly in a fresh copy

Three zombified piglins started at each of the four entrances, four to six blocks from the centre. After ten
settling ticks we applied one point of player damage to each mob and ran 480 ticks. All 12 targeted the player.
Four survived the window. The probe timed searches and recorded the returned nodes outside the timed section

| Start height | Searches | Unreachable | Repeats | Total ms | Repeat ms |
| -----------: | -------: | ----------: | ------: | -------: | --------: |
| 244          |       14 |          14 |       0 |    61.11 |      0.00 |
| 241          |       43 |          43 |      34 |     2.28 |      1.62 |

A repeat matched the same mob, start block, target entity and block, range, reach, search budget and node sequence.
At the entrances the paths still gave the mobs several steps. Below the entrances each path contained only the
start node. Three mobs repeated those searches at 20-tick intervals

Keep the retries. Even skipping every repeat would save at most 0.0034 ms per tick on average in this run.
Six distinct searches at the entrances took 23.86 ms in one tick

### First searches at the entrances

We repeated the setup with a 100-tick sprint and counted node expansions. The first 12 searches matched the
original start blocks, targets and ordered paths. The same six mobs searched on one tick. Their searches took
22.97 ms, including 19.07 ms (83%) in `NodeEvaluator.getNeighbors`. The counters add overhead

| Search | Expanded nodes | Best endpoint first seen | Nodes left in queue |
| -----: | -------------: | -----------------------: | ------------------: |
|      1 |            542 |                        5 |                   0 |
|      2 |            537 |                        2 |                   0 |
|      3 |            507 |                        5 |                   0 |
|      4 |            540 |                       96 |                   0 |
|      5 |            559 |                       84 |                  33 |
|      6 |            528 |                       97 |                   0 |

The six searches expanded 3,213 nodes and returned 12,891 neighbours. In the sprint, 21 of 24 JFR samples
inside `PathFinder.findPath` included `WalkNodeEvaluator.getNeighbors`. The stacks showed floor checks,
collision checks and path type lookups through Lithium

The player stood above the minecarts. With reach zero, A* needs the exact target block. Four searches emptied
their queues. Two hit the 560-node limit before the next pop. For a partial path, `Target.updateBest` keeps
the closest node found so far. The six searches expanded 2,924 nodes after finding their eventual endpoints

Keep the current stop conditions. A cap of 64 expansions would lose three endpoints in this tick. A cap of
100 would retain these six endpoints but lose one in the next tick, first found at expansion 101. The closest
endpoints were still more than two blocks from the target. An unexplored neighbour could give a closer route
