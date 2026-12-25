# Mod versions

[Benchmarks](README.md)

## Server performance mods

Both prepared fixtures use Minecraft 26.3, Fabric Loader 0.20.1, Fabric API 0.170.0+26.3 and Carpet 26.3+v260915.
The second adds these five JARs. The full pack used the same builds

| Mod            | Build             | Check for overlap in                      |
| -------------- | ----------------- | ----------------------------------------- |
| Lithium        | 0.26.6            | Collision, entity queries and block state |
| C2ME           | 0.4.2-alpha.0.126 | Chunk access, scheduling and generation   |
| FerriteCore    | 9.0.0             | Block states and retained memory          |
| ModernFix mVUS | 5.27.21-build.2   | Chunk references and resource loading     |
| VMP            | 0.2.0+beta.7.239  | Entity tracking and local mob caps        |

## Full pack

The [full-pack comparison](full-pack.md) used these 152 JARs plus the tick probe. The Takt runs added one JAR.
Each entry gives the file stem. Local builds use a generic `local` label. Some custom JARs are only available locally

<details>
<summary>Full pack inventory</summary>

```text
accelerated-decay-fabric-26.3.0.2   advancednetherite-fabric-2.4.4-26.3   almanac-fabric-26.3-1.26.11.1
anvilrestoration-26.3.0-2.7   appleskin-fabric-mc26.3-3.0.10   armor-hider-fabric-0.17.0+26.3
armor-stand-editor-2.14.0+26.3-rc-1   armored-elytra-1.16.0   AttributeFix-fabric-MC26.3-26.3.0.1
balm-fabric-26.3-26.3.0.4   BetterGardening-0.0.5   betterstats-5.10.0+fn-26.3   buffmobs-4.0.3+mc26.1-fabric
c2me-fabric-mc26.3-0.4.2-alpha.0.126   CauldronConcretePowder_fabric_mod   chefsdelight-1.0.61-fa-26.3
chisel-fabric-2.2.1+mc26.3   Chunky-Fabric-1.5.116   cloth-config-fabric-26.3.172   Clumps-fabric-26.3-26.3.2
collective-26.3.0-9.7   ConfigManager-fabric-26.3-1.1.6   craftingtweaks-fabric-26.3-26.3.0.2
cristellib-fabric-26.3-3.1.13   cryonicconfig-fabric-1.0.0+mc26.3   culturaldelights-26.3-0.19.8.5-refabricated
debugify-26.3.0.0   delightlib-26.09.16-26.3-fabric   diagonalfences-v26.3.0-mc26.3.x+fabric
diagonalwalls-v26.3.0-mc26.3.x+fabric   diagonalwindows-v26.3.0-mc26.3.x+fabric   disable-dimensions-0.12.0+mod
doubledoors-26.3.0-7.6   dungeons-and-taverns-6.2.0   dungeons-and-taverns-ancient-city-overhaul-4
dungeons-and-taverns-desert-temple-overhaul-2.2   dungeons-and-taverns-jungle-temple-overhaul-2.2
dungeons-and-taverns-mineshaft-overhaul-2.0.1   dungeons-and-taverns-nether-fortress-overhaul-3.2.1
dungeons-and-taverns-ocean-monument-overhaul-2.3   dungeons-and-taverns-pillager-outpost-overhaul-3.4.2
dungeons-and-taverns-stronghold-overhaul-3.0.1   dungeons-and-taverns-swamp-hut-overhaul-3
dungeons-and-taverns-woodland-mansion-overhaul-2.2.1   easyhopper-3.1+mc26.3-fabric   eunomia-fabric-0.3.19+26.3
Explorify v1.6.6.mod   fabric-api-0.170.0+26.3   fabric-carpet-26.3+v260915   fabric-language-kotlin-1.14.4-kotlin.2.5.0
FarmersDelight-26.3-3.6.32+refabricated   ferritecore-9.0.0-fabric   ForgeConfigAPIPort-v26.3.1-mc26.3.x-Fabric
friendsandfoes-fabric-5.0.9+mc26.3   friendstats-0.1.8   geckolib-fabric-26.3-5.5.7   Geophilic v3.7.mod
goats_elytra_trims   goats_tool_trims   gravestones-1.4.3+26.3+A   hapi-fabric-26.3-1.2.1
hybrid_birds-fabric-26.3-1.3.4   incendium-5.5.4+26.3-fabric-server   inventoryessentials-fabric-26.3-26.3.0.6
jamlib-fabric-2.3.3-26.3.x   jei-26.3-fabric-31.24.0.132   jeitrades-fabric-26.3-1.2.3   jeiworldgen-fabric-26.3-1.4.6
krypton-0.3.2   ledger-1.3.25   letmedespawn-fabric-26.3-1.26.11.1   libjf-26.3.2   lithium-fabric-0.26.6+mc26.3
lithostitched-2.0.8-fabric-26.3-local   lootr-fabric-26.3-1.25.42.124-local3
mcw-bridges-3.1.2-mc26.3fabric   mcw-doors-1.1.5-mc26.3fabric   mcw-fences-1.2.1-mc26.3fabric
mcw-furniture-3.4.2-mc26.3fabric   mcw-holidays-1.1.3-mc26.3fabric   mcw-lights-1.1.5-mc26.3fabric
mcw-paintings-1.1.0-mc26.3fabric   mcw-paths-1.1.1-mc26.3fabric   mcw-roofs-2.3.3-mc26.3fabric
mcw-stairs-1.0.2-mc26.3fabric   mcw-trapdoors-1.1.5-mc26.3fabric   mcw-windows-2.4.3-mc26.3fabric
mezz_config-26.3-fabric-0.7.6   mielon's-the-sift-2.0.7-mc26.3-fabric   mixintrace-1.0-26.1-universal
modernfix-5.27.21-build.2   MoogsEndStructures-universal-1.21-2.2.1   MoogsNetherStructures-universal-1.21-3.2.2
MoogsStructureLib-fabric-26.3-4.1.1   MoogsVoyagerStructures-universal-1.21-5.2.1   more-armor-trims-1.5.4.1-26.3
moredelight-26.09.16-26.3-fabric   mynethersdelight-3.3.0-1.10.4-fabric+26.3   naturalist-2.0.7-fabric-26.3
naturally_trimmed-3.6.1+26.3-fabric   netherportalfix-fabric-26.3-26.3.0.1   nofeathertrample-26.3.0-1.4
Nullscape_26.3_v2.0.1+26.3   pneumonocore-1.3.1+26.3+A   polydecorations-0.13.5+26.3   polymer-bundled-0.18.8+26.3
PrickleMC-fabric-MC26.3-26.3.0.2   puzzleslib-v26.3.19-mc26.3.x+fabric   local-buffmobs-rules-1.1.6
local-charoite-anvil-0.0.3   local-hybrid-birds-0.0.5   local-netherrack-despawn-0.0.1   ResourcefulLib-6.0.1
respackopts-26.3.0   rightclickharvest-fabric-4.7.2-26.3.x   rusticdelight-fabric-26.3-1.7.0
ScalableLux-fabric-mc26.3-0.3.0-alpha.0.7-all   servercore-fabric-1.5.21+26.3   servux-fabric-26.3-0.12.3
sound-physics-remastered-fabric-1.5.5+26.3   spark-1.10.199-fabric   standing_on_air-fabric-26.3-1.0.0
storagedelight-26.10.05-26.3-fabric   Structory_26.3_v1.3.18+26.3   structure_layout_optimizer-1.1.7+26.3-fabric
structurify-fabric-2.0.43+mc26.3   t_and_t-fabric-neoforge-1.13.13   tablist-fabric-26.3-1.8   tcdcommons-5.10.0+fn-26.3
tectonic-3.0.32-fabric-26.3   Terralith_26.3_v2.6.5+26.3   terratophilic-1.0.0-local.1+26.3
trade-cycling-fabric-1.0.23+26.3   travelersbackpack-fabric-26.3-11.4.8   ubesdelight-fabric-26.3-0.4.15
unified-xaero-worldmap-2.2.1-26.3-fabric   universalbonemeal-v26.3.1-mc26.3.x+fabric
universalenchants-v26.3.2-mc26.3.x+fabric   variantsandventures-fabric-1.0.30+mc26.3
villagerinabucket-fabric-26.3-1.0.0   villagernames-26.3.0-9.0   vmp-fabric-mc26.3-0.2.0+beta.7.239-all
voicechat-fabric-2.6.28+26.3   worldx_trees-1.0.2+fabric-26.3   XaeroHeadTracker-2.3.0-fabric-26.3
xaerominimap-fabric-26.3-26.6.3   xaeros-map-server-utils-1.1.0   xaeroworldmap-fabric-26.3-1.47.3
xmmp-1.3.0+26.2-fabric-local-serverfix.10   yet_another_config_lib_v3-3.9.12+26.3-fabric   zconfig-1.0.0+26.x
zfastnoise-1.1.3+26.3
```

</details>

## Source references

This earlier source inventory used VMP beta.7.238 and ModernFix build.1. Check the installed version and active
settings before assuming a patch overlaps

- **Lithium [0.26.6 for 26.3 Fabric](https://modrinth.com/mod/lithium/version/W9og9eYF)**

  170 rules from the shipped defaults, descriptions and dependency registry

- **VMP [0.2.0 beta.7.238 for 26.3](https://modrinth.com/mod/vmp-fabric/version/2TFDVjDf)**

  Check `vmp.mixins.json` and `Config.java` for 43 mixin entries plus initializer settings

- **FerriteCore [9.0.0 Fabric](https://modrinth.com/mod/ferrite-core/version/d5ddUdiB)**

  `FerriteConfig` defines six options across four optimization groups and their accessors

- **ModernFix mVUS [5.27.21-build.1 for 26.3](https://modrinth.com/mod/modernfix-mvus/version/ZZxMH54x)**

  `ModernFixEarlyConfig` loads 66 generated options and the internal core rule for this Fabric fork

- **C2ME [0.4.2 alpha.0.126 for 26.3](https://modrinth.com/mod/c2me-fabric/version/uJXIGMNg)**

  `settings.gradle` lists 19 project modules nested in the JAR. Track shims and dependencies separately

### Lithium math on 26.3

The published Lithium JAR uses the Vanilla sine index cast and folds the lookup table into one quadrant, with a special
value at half a turn. The release tag already contains a 26.4 RC2 change to the index rounding. The earlier
implementation in `CompactSineLUT` matches the 26.3 JAR's indexing

The position patch specializes direction offsets. Callers that rely on a zero offset returning the same object need
care, especially with mutable positions. The utility patch simplifies axis dispatch. Vanilla 26.3 already uses a static
array for `Direction.getRandom`. For Takt, look for a concrete traversal or allocation to remove before rewriting
arithmetic inside shared Minecraft methods
