# Takt documentation

[Project README](../README.md)

## Run a server

- [Server guide](server.md) covers installation, config, commands and farm stations
- [Features](features.md) lists config keys, defaults and required mods

## Develop Takt

- [Development](development.md) covers builds, GameTests and smoke tests
- [Contributing](../CONTRIBUTING.md) explains what to check before a PR
- [TODO](../TODO.md) lists the next changes

## Measure performance

- [Benchmarks](benchmarks/README.md) covers the test setup, mod versions and comparisons

### Experiments

- [Entity ticks](experiments/entity-ticks.md) covers collisions, movement buffers and mob sensors
- [Item transport](experiments/item-transport.md) covers drops, merging, water channels and sorters
- [Pathfinding](experiments/pathfinding.md) covers ground searches and terrain snapshots
- [Player saves](experiments/player-saves.md) covers save phases, worker queues and recovery
- [World generation and spawning](experiments/worldgen.md) covers chunk delivery, structures and spawn checks
- [Server workloads](experiments/server-workloads.md) covers selectors, portals, datapacks and region ticking
