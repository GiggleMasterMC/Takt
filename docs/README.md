# Takt documentation

[Project README](../README.md)

## Run a server

- [Server guide](server.md) covers installation, config, commands and farm stations
- [Features](features.md) lists config keys, defaults and required mods

## Develop Takt

- [Development](development.md) covers builds, GameTests and Fabric integration tests
- [Contributing](../CONTRIBUTING.md) explains what to check before a PR
- [TODO](../TODO.md) lists the next changes

## Measure performance

- [Benchmarks](benchmarks/README.md) covers the test setup, mod versions and comparisons

### Experiments

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

- [Piston movement](experiments/pistons.md) - Sweep geometry, moving targets and collision queries
- [Collisions](experiments/collisions.md) - Block contacts, voxel boundaries and fluids
- [Entity movement](experiments/entity-movement.md) - Movement queues, visited blocks and mob sensors
- [Entity tracking](experiments/tracking.md) - VMP staging and player range checks
- [Item transport](experiments/item-transport.md) - Resting drops, merging, water channels and sorters
- [TNT explosions](experiments/explosions.md) - Block rays, chunk reads, damage, knockback and drops
- [Pathfinding](experiments/pathfinding.md) - Shared routes, search limits and partial paths
- [Player saves](experiments/player-saves.md) - Save deadlines, worker queues and recovery
- [World generation and spawning](experiments/worldgen.md) - Chunk delivery, structures and spawn checks
- [Server workloads](experiments/server-workloads.md) - Portals, selectors, combat, inventory and region ticking
