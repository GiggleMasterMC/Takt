# Takt features

Parent: [Documentation index](README.md)

Set the feature ID in `config/takt.properties` and restart. Use `/takt status` to check what loaded

Indented options require their group. Each keeps its own default unless you override it

Gradle reads package and mixin annotations. Run `./gradlew updateFeatureDocs` after changing a feature

- `integration.carpet` (On by default)
  Initialize the Fabric packet context for Carpet players
  Requires `carpet`, `fabric-networking-api-v1`

- `integration.lithium` (On by default)
  Use section counts, skip TNT air rays, stream axis collisions and check moving pistons against the live border
  Adapts `mixin.blockcontacts`, `mixin.pistonmovement`, `mixin.tnt.rays`, `mixin.tnt.stacks`
  Requires `lithium`

- `integration.spark` (On by default)
  Show Spark tick statistics when Spark is installed
  Requires `spark`

- `integration.vmp` (On by default)
  Reuse unchanged staging sections and skip redundant player tracking scans
  Adapts `mixin.entitytracking`
  Requires `vmp`

- `mixin.autosave` (On by default)
  Spread periodic player saves and flush player data before replacing it

- `mixin.blockcontacts` (On by default)
  Reduce block contact allocations and skip clear block sweeps for resting items

- `mixin.diagnostics` (On by default)
  Measure completed ticks and structure template loads on demand

- `mixin.entitymovement` (On by default)
  Reduce the initial allocation for entity movement records

- `mixin.entitytracking` (On by default)
  Reuse the tracked section while an entity stays inside it

- `mixin.environmentscan` (On by default)
  Reuse the chunk and next block state in vertical world generation scans with adjacent block tests

- `mixin.inventory` (Off by default)
  Skip unrelated single-item advancement checks on inventory changes

- `mixin.pistonmovement` (On by default)
  Skip redundant extensions, air branches and TNT collision work. Reuse piston bounds and branch states

- `mixin.portals` (On by default)
  Reuse the current chunk while reading portal creation candidates

- `mixin.spawning` (On by default)
  Skip redundant lookups during natural spawning

- `mixin.structurebounds` (On by default)
  Use verified template dimensions when loading saved jigsaw pieces

- `mixin.templateconversion` (On by default)
  Prepare old pack structure templates at server startup

- `mixin.tnt` (On by default)
  Control TNT explosion optimizations and their mod adapters

  - `mixin.tnt.damage` (On by default)
    Skip damage calls between primed TNT with the standard calculator. Keep knockback

  - `mixin.tnt.drops` (On by default)
    Process shuffled blocks against live state and skip full stacks when merging drops

  - `mixin.tnt.rays` (On by default)
    Trace TNT rays in block order and delegate counted or terrain rays to Lithium when active

  - `mixin.tnt.stacks` (On by default)
    Share equal velocities in dense TNT stacks and narrow long falls over clear floors

  - `mixin.tnt.targets` (Off by default)
    Reserve space for TNT explosion targets in dense sections

  - `mixin.tnt.teams` (On by default)
    Skip the target team lookup between primed TNT when the source has no team

  - `mixin.tnt.visibility` (On by default)
    Process TNT hits in order and skip sight rays across verified air between charges

- `mixin.watercurrent` (Off by default)
  Read straight water currents for dropped items from one loaded section

- `rule.netherfarm` (Off by default)
  Limit natural monster spawns below active farm stations
