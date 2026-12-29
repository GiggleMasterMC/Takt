# Run Takt on a server

[Project README](../README.md)

## Install

Use a dedicated Minecraft 26.3 server with Fabric Loader 0.20.1 or newer and Java 25 or newer. Check the
[release notes](https://github.com/GiggleMasterMC/Takt/releases/latest) for the build you download. Put the
[Takt JAR](https://github.com/GiggleMasterMC/Takt/releases/latest) in `mods/` and restart the server. Takt bundles
the Fabric modules it needs for commands. Carpet support also needs `fabric-networking-api-v1`

Run `/takt status` as an operator. Check `/takt status inactive` for disabled features and `/takt status active` for
enabled ones. Use `/takt status integration.carpet` to see why a specific feature is on or off

## Change a setting

Takt creates `config/takt.properties` on first startup and appends missing options as comments on later starts.
Find the key in the [feature list](features.md). To disable staggered player saves, set

```properties
mixin.autosave=false
```

Run `/takt config check` to preview the next startup. Restart to apply the change. Invalid values disable the affected
feature and appear in the server log

## TNT settings

Run `/takt status mixin.tnt` to see the seven switches and why each one is active or inactive.
The default is `[6/7]`. Only `mixin.tnt.targets` is off. Set `mixin.tnt.damage=false` if a mod needs
every damage callback between primed TNT charges

Set `mixin.tnt=false` to disable the whole group, including Lithium's TNT adapter. A child set to `true`
cannot override a disabled group. To disable only the block rays, leave the group on and set
`mixin.tnt.rays=false`. Lithium's other adapters keep their own settings

When upgrading from the separate explosion settings, replace the `mixin.explosion` prefix with `mixin.tnt.`
on each override in `config/takt.properties`. Keep the suffix and value. For example, a custom damage setting
becomes `mixin.tnt.damage=true`. Takt ignores old keys and leaves the file entries in place.
After the upgrade, run `/takt status mixin.tnt` to verify the active settings

## Measure tick time

Run `/takt sample start 1200` during the workload you want to measure. Use `/takt sample status` to see progress and
the last completed sample. The report includes tick times, server thread allocations, process CPU time and GC counters
when available

Use `/takt sample stop` to finish on the next completed tick or cancel an empty sample. With Spark installed, the
status output also shows rolling TPS and MSPT. Use
[Spark](https://spark.lucko.me/docs/guides/Finding-lag-spikes)
to see which calls took time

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
