# Takt features

Parent: [Documentation index](README.md)

Gradle generates this list from the package annotations. Run `./gradlew updateFeatureDocs` after changing a feature

Set the feature ID in `config/takt.properties` and restart. Use `/takt status` to check what loaded

- `integration.carpet` (On by default)
  Initialize the Fabric packet context for Carpet players
  Requires `carpet`, `fabric-networking-api-v1`

- `integration.lithium` (On by default)
  Use Lithium's section counts to skip block sweeps for resting items
  Requires `lithium`

- `integration.lithiumrays` (On by default)
  Skip TNT block rays when Lithium discards air hits and their count
  Requires `lithium`

- `integration.spark` (On by default)
  Show Spark tick statistics when Spark is installed
  Requires `spark`

- `integration.vmp` (On by default)
  Reuse unchanged staging sections and skip redundant player tracking scans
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

- `mixin.explosiondrops` (On by default)
  Skip merge attempts against full explosion drop stacks

- `mixin.explosionrays` (On by default)
  Trace TNT through verified air with precomputed steps and preserve vanilla block order

- `mixin.explosionvisibility` (Off by default)
  Skip clear TNT explosion rays and damage calculations between primed TNT

- `mixin.inventory` (Off by default)
  Skip unrelated single-item advancement checks on inventory changes

- `mixin.portals` (On by default)
  Reuse the current chunk while reading portal creation candidates

- `mixin.spawning` (On by default)
  Skip redundant lookups during natural spawning

- `mixin.structurebounds` (On by default)
  Use verified template dimensions when loading saved jigsaw pieces

- `mixin.watercurrent` (Off by default)
  Read straight water currents for dropped items from one loaded section

- `rule.netherfarm` (Off by default)
  Limit natural monster spawns below active farm stations
