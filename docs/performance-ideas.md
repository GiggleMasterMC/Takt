# Server performance ideas

Parent: [Documentation index](README.md)

Stuff to profile before writing another patch. The owner is where the fix would go if the numbers hold up

## Contents

- [Server performance ideas](#server-performance-ideas)
  - [Contents](#contents)
  - [Measured changes](#measured-changes)
  - [First measurements](#first-measurements)
  - [Follow-up candidates](#follow-up-candidates)
  - [Existing coverage](#existing-coverage)

## Measured changes

These are Java 25 measurements of individual paths on Minecraft 26.3. GameTests check behavior. A pack profile is still needed to put the timings in context

| Path | Result |
| --- | --- |
| Moving block contacts | Walking the two endpoint boxes directly saved 48 B per call. Item-sized boxes went from 102.27 to 84.54 ns and player-sized boxes from 255.49 to 239.02 ns, using the median of three fresh JVMs. The GameTests check 2,056 traces against Vanilla and visit both water and lava in a test world |
| Spawning structure lookups | With RagCity's C2ME, extending the ready-chunk shortcut to more call sites sped up a five-chunk lookup from 62.23 to 52.39 ns with four ready chunks. It slowed the all-fallback case from 63.58 to 96.97 ns. The existing shortcut stays. Indexed iteration over structure pieces also stays out: both loops allocated 0 B in the warmed-up test |
| Autosave player selection | A cursor saved 47 ns per cycle at six players and 191 ns at ten on a stable roster. Replacing one player per cycle made selection slower at both counts and allocated another 792 B. The current scan stays. The GameTest checks that late arrivals are saved and successful early writes are skipped at the deadline |
| Mob sight cache | Sharing a single empty set until the first result saved 400 B for an unused cache and 200 B for the visible-only case. The cache-hit timings overlapped between JVMs and neither cache design showed a clear overall win. Keep Vanilla's sets until a pack profile shows enough memory tied up in unused caches |

## First measurements

| Candidate | Owner | What to check |
| --- | --- | --- |
| Tick time diagnostics | Takt | Read Minecraft's 100-tick buffer on the server thread and report median, p95 and max. Use a short JFR recording to see where CPU time, allocations, GC and I/O come from [JFR recording API](https://docs.oracle.com/en/java/javase/25/docs/api/jdk.jfr/jdk/jfr/Recording.html) |
| Block contacts for moving items | Takt | Compare the patch in a pack with Lithium and ServerCore. Run the same setup with moving and settled drops. Check pickup, despawn and allocations per tick [Lithium movement collision](https://github.com/CaffeineMC/lithium/blob/0ea415d01400d15460c3d30b6b4394301731c06a/common/src/main/java/net/caffeinemc/mods/lithium/mixin/entity/collisions/movement/EntityMixin.java) |
| Ichor contact | The Sift | `IchorRegeneration.isTouching` and its chunk lookup showed up in a pack profile. Try primitive bounds and reuse the loaded chunk when the box fits inside it. Test borders, fluids, cauldrons and Ichor in other dimensions [The Sift](https://modrinth.com/mod/mielons-the-sift) |
| Despawn configuration | Naturalist | Check string allocations in `NaturalistConfig.mobName` with a lot of Naturalist mobs. Cache the type name if that's where the allocations are. Keep reading the settings on each check so reloads, aliases and spawn filters still work [Naturalist](https://modrinth.com/mod/naturalist) |
| Chunk loading when players spread out | Server pack | Run the same routes with one, two and three C2ME workers. Keep world generation and simulation distance fixed and test fresh and stored chunks separately. Record time until the chunk is visible, MSPT p95/p99 and queue growth [C2ME No-Tick](https://github.com/RelativityMC/C2ME-fabric/blob/c3b1aaefbc0a2f1837000a05e12103b7d6c8a5ca/c2me-notickvd/src/main/java/com/ishland/c2me/notickvd/common/NoTickSystem.java) |

## Follow-up candidates

| Candidate | Owner | What to check |
| --- | --- | --- |
| Player save time | Takt | Time NBT capture, compression, writes and disk flushes separately with normal and large inventories. If compression or disk I/O costs enough, test them on a worker with detached NBT. Keep writes in order per player and test retry, logout, manual save, shutdown and reload [Paper incremental saves](https://github.com/PaperMC/Paper/blob/main/paper-server/patches/features/0014-Incremental-chunk-and-player-saving.patch) |
| Map traffic during exploration | XMMP or server pack | Run the same routes with map sync on and off and use the ACK, byte and queue counters already there. Measure regular chunk delivery, Netty CPU and map ACK latency. Check fair share, dimension switches and eventual delivery [Krypton compression](https://github.com/astei/krypton/blob/bc08466ff900d97b27bfabcde92005b4774717e8/src/main/java/me/steinborn/krypton/mixin/shared/network/pipeline/compression/ConnectionMixin.java) |
| Entity air supply | Takt | Check with JFR if the common air value still gets boxed after the JIT has warmed up. If it does, test reuse with drowning, water breathing and entity data synchronization. This barely showed up in the earlier profile |
| Farm timing and lighting | Server pack or upstream mods | Reproduce the load from an expensive farm first. Check hopper throughput, observer and piston pulse order, lighting at chunk borders and what happens after a save and reload [Alternate Current](https://github.com/SpaceWalkerRS/alternate-current/blob/main/README.md#how-does-it-work) · [ScalableLux](https://github.com/RelativityMC/ScalableLux/blob/ver/26.3.0/TECHNICAL_DETAILS.md) |

## Existing coverage

- VMP tracks players by area and keeps local mob caps in arrays. Leave those patches on when measuring spawning [VMP local mob caps](https://github.com/RelativityMC/VMP-fabric/blob/60888c93f4ccf593f1172b4ba71fa1a3b1cfa9ee/src/main/java/com/ishland/vmp/mixins/general/spawn_density_cap/MixinSpawnDensityCapperDensityCap.java)
- ModernFix reuses the map view from `ChunkAccess.getAllReferences()`. Takt changes the chunk lookup just before that call [ModernFix map view](https://github.com/coredex-source/ModernFix---mVUS/blob/6098e7ae44fb9c7f484ae77d97570b212d5f2f4d/src/main/java/org/embeddedt/modernfix/common/mixin/perf/ticking_chunk_alloc/ChunkAccessMixin.java#L17-L34)
- C2ME schedules chunk work and supplies the executor ScalableLux uses in this setup. Measure them together before changing the worker count [C2ME lighting integration](https://github.com/RelativityMC/C2ME-fabric/blob/c3b1aaefbc0a2f1837000a05e12103b7d6c8a5ca/c2me-threading-lighting/src/main/java/com/ishland/c2me/threading/lighting/mixin/scalablelux/MixinSchedulingUtil.java#L32-L52)

Block contacts and spawning use the state of the current tick. Contacts can run a callback on each visited block and stop mid-traversal. Spawning reads and updates shared mob caps. Moving those paths to workers means copying world state and checking that it still matches before applying each result

Keep the rest of the pack fixed in an A/B test. Record p95 and p99 tick times and track retained heap separately from bytes allocated per tick. Check that the same things still happen in-game
