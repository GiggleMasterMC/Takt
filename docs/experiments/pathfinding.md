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

## Next test

Profile node expansion with Lithium active. For one navigation type, copy a bounded snapshot of ready chunks on the
owning thread. Track mob and goal request IDs and terrain versions. Check those, the mob position and the terrain
before applying the path on the navigation thread. Count copies, stale results and synchronous replans
