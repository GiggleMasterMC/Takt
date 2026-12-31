# Run Takt on a server

[Project README](../README.md)

## Install

Takt requires a dedicated Minecraft 26.3 server, Fabric Loader 0.20.1 or later and Java 25 or later.
Check the [release notes](https://github.com/GiggleMasterMC/Takt/releases/latest), put the
[Takt JAR](https://github.com/GiggleMasterMC/Takt/releases/latest) in `mods/` and restart.
Takt bundles its command dependencies. Carpet also needs `fabric-networking-api-v1`

As an operator, run `/takt status`. Filter by `active`, `inactive` or feature ID.
For example, `/takt status integration.carpet` explains whether Carpet support loaded

## Change a setting

Takt creates `config/takt.properties` on first startup and appends missing options as comments on later starts.
Find the key in the [feature list](features.md). To disable staggered player saves, set

```properties
mixin.autosave=false
```

Run `/takt config check` to preview the next startup. Restart to apply the change. Invalid values disable the affected
feature and appear in the server log

## TNT settings

`/takt status mixin.tnt` lists all seven switches. Only `mixin.tnt.targets` defaults to off.
Set `mixin.tnt.damage=false` if a mod needs every damage callback between primed TNT charges

`mixin.tnt=false` overrides every child setting and disables Lithium's TNT adapter.
To disable only block rays, set `mixin.tnt.rays=false`. Other Lithium adapters keep their own settings

For older configs, replace the `mixin.explosion` prefix with `mixin.tnt.` and keep the suffix and value,
as in `mixin.tnt.damage=true`. Takt ignores old keys. Verify the result with `/takt status mixin.tnt`

## Measure tick time

Start a sample with `/takt sample start 1200`. Run `/takt sample status` for progress, tick times,
server thread allocations, process CPU time and available GC counters. `/takt sample stop` ends the sample
after the next tick or cancels an empty one

[Spark](https://spark.lucko.me/docs/guides/Finding-lag-spikes) adds rolling TPS and MSPT to the status
and can profile individual calls

### Check player saves

`/takt status` shows early save attempts and the last and slowest periodic saves. Check how much deadline time went
to player NBT, chunk saves and other server work. These timings cover periodic saves on the server thread

### Check structure loads

Run `/takt sample start 1200 templates` while players explore. Use `/takt sample templates [page]` after the sample
to see which templates Minecraft loaded or converted. Check reloads and cache removals before investigating repeat loads

Takt counts completed cache misses, including failed lookups and loads on worldgen threads. The per-template report
tracks the first 4,096 IDs. The totals cover all completed attempts

## Farm stations

Set `rule.netherfarm=true` in `config/takt.properties`. Add one file per station under `config/takt/farms/` and restart.
For a gold farm, create `gold.properties` with the coordinates of the station

```properties
dimension=minecraft:the_nether
centerX=100
centerZ=200
roofY=auto
belowRoofPercent=5
```

The station activates when a player stands above the roof and within 16 blocks of the center on both axes. Within
128 blocks of that player, this example allows 5% of eligible natural monster spawn attempts below the roof. Use
`0` to block them all or `100` to allow them all. A nearby player outside the active stations keeps normal spawns

With `roofY=auto`, Takt looks for the highest bedrock block in the upper half of the center column in a dimension
with a ceiling. The height stays fixed until the level unloads. If the center chunk or the bedrock is missing,
Takt allows spawns and retries on the first eligible check at least 20 ticks later

For an open dimension, set a fixed height such as `roofY=64` and use the matching dimension ID, such as
`minecraft:overworld`. Check `/takt status rule.netherfarm` after restart
