package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.features.tnt.BlastGeometry;
import io.github.smolblackhole.takt.features.tnt.ExplosionVisibility;
import io.github.smolblackhole.takt.features.tnt.TntRays;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.TestRoster;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import io.github.smolblackhole.takt.math.ExplosionRays;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionRayTests {
    private static final long[] SEEDS = {0, 17, 187235};

    @GameTest
    public void preserveTerrainOrderAtSectionCorner(GameTestHelper test)
            throws ReflectiveOperationException {
        var level = test.getLevel();
        var trace = ServerExplosion.class.getDeclaredMethod("calculateExplodedPositions");
        trace.setAccessible(true);
        try (var fixture = ExplosionFixture.atSectionBoundary(test)) {
            var source = fixture.charge(-0.5, 0, 0);
            var origin = source.blockPosition();
            fixture.set(origin.east(), Blocks.GLASS);
            fixture.set(origin.below(), Blocks.OBSIDIAN);
            fixture.set(origin.west(), Blocks.NETHERRACK);
            fixture.set(origin.north(), Blocks.WATER);
            for (long seed : SEEDS) {
                var control =
                        blast(level, source, new EntityBasedExplosionDamageCalculator(source) {});
                var candidate = blast(level, source, null);
                var random = level.getRandom();
                random.setSeed(seed);
                int loops = GameTestPaths.terrainLoops;
                var expected = (List<?>) trace.invoke(control);
                long next = random.nextLong();
                test.assertValueEqual(GameTestPaths.terrainLoops, loops, "Custom calculator");
                random.setSeed(seed);
                var actual = (List<?>) trace.invoke(candidate);
                test.assertTrue(expected.equals(actual), "Ordered terrain hits for seed " + seed);
                test.assertValueEqual(random.nextLong(), next, "RNG after terrain rays");
                boolean own =
                        GameTestPaths.enabled("mixin.tnt.rays")
                                && !FabricLoader.getInstance().isModLoaded("lithium");
                test.assertValueEqual(
                        GameTestPaths.terrainLoops - loops, own ? 1 : 0, "Terrain owner");
            }
        }
        test.succeed();
    }

    @GameTest
    public void respectRayOverrideWithoutPlayers(GameTestHelper helper) {
        helper.assertTrue(helper.getLevel().players().isEmpty(), "No packet recipients");
        try (var fixture = ExplosionFixture.inAir(helper)) {
            checkRayOverride(helper, fixture.charge(0, 0, 0));
        }
        helper.succeed();
    }

    @GameTest
    public void respectRayOverrideWithPacketRecipient(GameTestHelper helper) throws IOException {
        try (var fixture = ExplosionFixture.inAir(helper);
                var roster = new TestRoster(helper)) {
            var source = fixture.charge(0, 0, 0);
            roster.connect(0).setPos(source.position().add(16, 0, 0));
            checkRayOverride(helper, source);
        }
        helper.succeed();
    }

    private static void checkRayOverride(GameTestHelper helper, PrimedTnt source) {
        var level = helper.getLevel();
        int before = GameTestPaths.rayOverrideCalls;
        GameTestPaths.rayOverrideSource = source;
        try {
            level.getRandom().setSeed(17);
            level.explode(
                    source,
                    null,
                    null,
                    source.position(),
                    4,
                    false,
                    Level.ExplosionInteraction.TNT);
            helper.assertValueEqual(
                    GameTestPaths.rayOverrideCalls - before, 1, "Earlier ray override");
            helper.assertValueEqual(
                    level.getRandom().nextLong(),
                    RandomSource.create(17).nextLong(),
                    "Override RNG");
        } finally {
            GameTestPaths.rayOverrideSource = null;
        }
    }

    @GameTest
    public void respectForeignCalculatorSource(GameTestHelper helper)
            throws ReflectiveOperationException {
        var level = helper.getLevel();
        var trace = ServerExplosion.class.getDeclaredMethod("calculateExplodedPositions");
        trace.setAccessible(true);
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var origin = fixture.origin();
            var shields = List.of(origin.below(), origin.east(), origin.north(2));
            for (var pos : shields) {
                fixture.set(pos, Blocks.OBSIDIAN);
            }
            var tnt = fixture.charge(0, 0, 0);
            var skull = new WitherSkull(EntityTypes.WITHER_SKULL, level);
            skull.setDangerous(true);
            // A subclass keeps the same skull callbacks but forces the original ray loop
            var control = new EntityBasedExplosionDamageCalculator(skull) {};
            var calculator = new EntityBasedExplosionDamageCalculator(skull);
            var random = level.getRandom();
            for (long seed : SEEDS) {
                var reference = blast(level, tnt, control);
                var candidate = blast(level, tnt, calculator);
                var explosion = blast(level, tnt, calculator);
                if (FabricLoader.getInstance().isModLoaded("lithium")) {
                    skipAir(reference);
                    skipAir(candidate);
                    skipAir(explosion);
                }
                random.setSeed(seed);
                var expected = (List<?>) trace.invoke(reference);
                long next = random.nextLong();
                helper.assertTrue(expected.containsAll(shields), "Wither skull hits obsidian");

                random.setSeed(seed);
                var actual = (List<?>) trace.invoke(candidate);
                helper.assertTrue(expected.equals(actual), "Ordered skull hits for seed " + seed);
                helper.assertValueEqual(random.nextLong(), next, "Next draw for seed " + seed);

                // A foreign calculator must still reach the original ray loop
                random.setSeed(seed);
                int loops = GameTestPaths.rayLoops;
                helper.assertValueEqual(
                        explosion.explode(), expected.size(), "Explosion hit count");
                helper.assertValueEqual(
                        GameTestPaths.rayLoops - loops, 1, "Foreign calculator fallback");
                helper.assertValueEqual(random.nextLong(), next, "Next draw after explosion");
            }
            var other = new EntityBasedExplosionDamageCalculator(fixture.charge(0, 0, 0));
            helper.assertTrue(
                    BlastGeometry.find(blast(level, tnt, other), other) == null, "Different TNT");
        }
        helper.succeed();
    }

    private static void skipAir(ServerExplosion explosion) throws ReflectiveOperationException {
        ServerExplosion.class.getMethod("lithium$setSkipAir").invoke(explosion);
        ServerExplosion.class.getMethod("lithium$setSkipAirWithoutCounting").invoke(explosion);
    }

    private static ServerExplosion blast(
            ServerLevel level, PrimedTnt tnt, ExplosionDamageCalculator calculator) {
        return new ServerExplosion(
                level,
                tnt,
                null,
                calculator,
                tnt.position(),
                4,
                false,
                Explosion.BlockInteraction.KEEP);
    }

    @GameTest
    public void skipOnlyProvenShieldPalettes(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.inAir(helper)) {
            // Use a fresh section so other tests cannot leave entries in its palette
            var tnt = fixture.charge(0, 96, 0);
            var center = tnt.blockPosition();
            var calculator = new EntityBasedExplosionDamageCalculator(tnt);
            var explosion = blast(helper.getLevel(), tnt, calculator);
            fixture.set(center.below(), Blocks.OBSIDIAN);
            fixture.set(center.east(), Blocks.BEDROCK);
            int before = GameTestPaths.blastSectionScans;
            helper.assertTrue(BlastGeometry.canSkipAirRays(explosion, calculator), "Only shields");
            helper.assertValueEqual(GameTestPaths.blastSectionScans - before, 0, "Palette proof");

            var outside = center.west(8);
            fixture.set(outside, Blocks.GLASS);
            helper.assertTrue(
                    BlastGeometry.canSkipAirRays(explosion, calculator), "Glass outside the blast");
            helper.assertValueEqual(GameTestPaths.blastSectionScans - before, 1, "Clipped scan");

            fixture.set(outside, Blocks.AIR);
            var chunk = helper.getLevel().getChunkAt(center);
            helper.assertTrue(
                    chunk.getSection(chunk.getSectionIndex(center.getY()))
                            .maybeHas(state -> state.is(Blocks.GLASS)),
                    "Removed glass remains in the palette");
            helper.assertTrue(
                    BlastGeometry.canSkipAirRays(explosion, calculator), "Ignore stale glass");
            fixture.set(center.west(7), Blocks.GLASS);
            helper.assertFalse(
                    BlastGeometry.canSkipAirRays(explosion, calculator), "Glass on the blast edge");
        }
        helper.succeed();
    }

    @GameTest
    public void preserveRaysWhenTheOriginChanges(GameTestHelper helper)
            throws ReflectiveOperationException {
        var level = helper.getLevel();
        var trace = ServerExplosion.class.getDeclaredMethod("calculateExplodedPositions");
        trace.setAccessible(true);
        try (var fixture = ExplosionFixture.atSectionBoundary(helper)) {
            var tnt = fixture.charge(-0.5, 0, 0);
            var origin = tnt.blockPosition();
            fixture.set(origin.west(), Blocks.AIR);
            var calculator = new EntityBasedExplosionDamageCalculator(tnt);
            var control = new EntityBasedExplosionDamageCalculator(tnt) {};
            boolean canSkip =
                    GameTestPaths.enabled("integration.lithium")
                            && GameTestPaths.enabled("mixin.tnt.rays");
            for (var block : List.of(Blocks.OBSIDIAN, Blocks.AIR, Blocks.GLASS)) {
                fixture.set(origin, block);
                var reference = blast(level, tnt, control);
                var candidate = blast(level, tnt, calculator);
                if (FabricLoader.getInstance().isModLoaded("lithium")) {
                    skipAir(reference);
                    skipAir(candidate);
                }
                var random = level.getRandom();
                random.setSeed(17);
                var expected = (List<?>) trace.invoke(reference);
                long next = random.nextLong();
                random.setSeed(17);
                int loops = GameTestPaths.rayLoops;
                @SuppressWarnings("unchecked")
                var actual = (List<BlockPos>) trace.invoke(candidate);
                helper.assertTrue(expected.equals(actual), "Ordered hits from " + block);
                helper.assertValueEqual(random.nextLong(), next, "Next draw from " + block);
                boolean skip = canSkip && block != Blocks.GLASS;
                helper.assertValueEqual(
                        GameTestPaths.rayLoops - loops, skip ? 0 : 1, "Ray path from " + block);
                if (block == Blocks.OBSIDIAN) {
                    helper.assertTrue(actual.isEmpty(), "Shield stops every ray at the origin");
                    // A later hook can add hits even to an initially empty list
                    actual.add(origin);
                    helper.assertTrue(actual.contains(origin), "Mutable ray result");
                } else if (block == Blocks.GLASS) {
                    helper.assertTrue(actual.contains(origin), "Breakable origin reaches fallback");
                }
            }
        }
        helper.succeed();
    }

    @GameTest
    public void leaveUnknownRayGeometryToTheOriginalLoop(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var tnt = fixture.charge(32768, 0, 0);
            var pos = tnt.blockPosition();
            int x = pos.getX() >> 4;
            int z = pos.getZ() >> 4;
            var chunks = level.getChunkSource();
            helper.assertTrue(chunks.getChunkNow(x, z) == null, "Distant chunk is absent");
            var calculator = new EntityBasedExplosionDamageCalculator(tnt);
            var explosion = blast(level, tnt, calculator);
            helper.assertTrue(BlastGeometry.find(explosion, calculator) == null, "Unknown shields");
            helper.assertFalse(
                    BlastGeometry.canSkipAirRays(explosion, calculator), "Unknown air positions");
            helper.assertTrue(chunks.getChunkNow(x, z) == null, "Probe did not load a chunk");
        }
        helper.succeed();
    }

    @GameTest
    public void advanceEveryRayInVanillaOrder(GameTestHelper helper) {
        var steps = vanillaSteps();
        helper.assertValueEqual(ExplosionRays.BATCH_SIZE, 8, "Directions per batch");
        helper.assertValueEqual(ExplosionRays.BATCH_COUNT * 8, steps.size(), "All directions");
        for (int batch = 0; batch < ExplosionRays.BATCH_COUNT; batch++) {
            var coordinates = new double[24];
            for (int i = 0; i < 23; i++) {
                ExplosionRays.advance(batch, coordinates);
            }
            for (int lane = 0; lane < 8; lane++) {
                int ray = batch * 8 + lane;
                var point = Vec3.ZERO;
                for (int i = 0; i < 23; i++) {
                    point = point.add(steps.get(ray));
                }
                var actual =
                        new Vec3(coordinates[lane], coordinates[lane + 8], coordinates[lane + 16]);
                helper.assertValueEqual(actual, point, "Repeated addition for ray " + ray);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void preserveFirstVisitsAcrossSectionCorners(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var tnt = fixture.charge(0, 0, 0);
            var calculator = new EntityBasedExplosionDamageCalculator(tnt);
            var space = BlastGeometry.find(blast(helper.getLevel(), tnt, calculator), calculator);
            helper.assertTrue(space != null, "Clear blast volume");
            // Reuse empty geometry where all three low coordinate nibbles wrap
            for (var center : List.of(Vec3.ZERO, new Vec3(-16, -32, -48))) {
                var vanilla = RandomSource.create(17);
                var batched = RandomSource.create(17);
                var expected = reference(center, vanilla);
                var actual = TntRays.trace(center, space, batched);
                helper.assertTrue(expected.equals(actual), "Ordered air hits around " + center);
                helper.assertValueEqual(batched.nextLong(), vanilla.nextLong(), "Next draw");
            }
        }
        helper.succeed();
    }

    @GameTest
    public void preserveAirOrderAndRandomDraws(GameTestHelper helper)
            throws ReflectiveOperationException {
        var level = helper.getLevel();
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var origin = fixture.origin();
            var center = Vec3.atBottomCenterOf(origin);
            var tnt = new PrimedTnt(level, center.x, center.y, center.z, null);
            var calculator = new EntityBasedExplosionDamageCalculator(tnt);
            var explosion = blast(level, tnt, calculator);
            if (GameTestPaths.enabled("integration.lithium")) {
                skipAir(explosion);
                int loops = GameTestPaths.rayLoops;
                helper.assertValueEqual(explosion.explode(), 0, "Air hits ignored");
                helper.assertValueEqual(GameTestPaths.rayLoops, loops, "Lithium skipped TNT rays");
                var counted = blast(level, tnt, calculator);
                skipAir(counted);
                ServerExplosion.class.getMethod("lithium$setSkipAir").invoke(counted);
                var control = blast(level, tnt, new EntityBasedExplosionDamageCalculator(tnt) {});
                ServerExplosion.class.getMethod("lithium$setSkipAir").invoke(control);
                var random = level.getRandom();
                random.setSeed(17);
                int expectedCount = control.explode();
                long next = random.nextLong();
                random.setSeed(17);
                int before = GameTestPaths.rayLoops;
                helper.assertValueEqual(
                        counted.explode(), expectedCount, "Restored Lithium hit count");
                helper.assertValueEqual(
                        GameTestPaths.rayLoops - before, 1, "Lithium resumed counting");
                helper.assertValueEqual(random.nextLong(), next, "Next draw after counting");
            }
            var floor = origin.below();
            var wall = origin.east(2);
            fixture.set(floor, Blocks.OBSIDIAN);
            fixture.set(wall, Blocks.BEDROCK);
            var space = BlastGeometry.find(explosion, calculator);
            helper.assertTrue(space != null, "Air with two shield blocks");
            helper.assertTrue(
                    BlastGeometry.canSkipAirRays(explosion, calculator), "Shield-only volume");
            for (long seed : SEEDS) {
                var vanilla = RandomSource.create(seed);
                var standalone = RandomSource.create(seed);
                var lithium = RandomSource.create(seed);
                var expected = reference(center, vanilla, floor, wall);
                var actual = TntRays.trace(center, space, standalone);
                helper.assertTrue(expected.equals(actual), "Ordered air hits for seed " + seed);
                TntRays.consumeStrengths(lithium);
                long next = vanilla.nextLong();
                helper.assertValueEqual(standalone.nextLong(), next, "Vanilla next draw");
                helper.assertValueEqual(lithium.nextLong(), next, "Lithium next draw");
            }
            // Translate by whole sections to reuse the same shield cells at a negative integer
            // corner
            var corner =
                    new BlockPos(
                            (origin.getX() & 15) - 16, origin.getY(), (origin.getZ() & 15) - 16);
            var point = Vec3.atLowerCornerOf(corner);
            var expectedHits =
                    reference(point, RandomSource.create(17), corner.below(), corner.east(2));
            helper.assertTrue(
                    expectedHits.equals(TntRays.trace(point, space, RandomSource.create(17))),
                    "Ordered hits at a negative block corner");
            var eye = Vec3.atCenterOf(origin);
            var target = new AABB(wall).deflate(0.01);
            helper.assertFalse(
                    ExplosionVisibility.isFullyVisible(level, eye, target), "Bedrock blocks sight");
            helper.assertTrue(
                    ExplosionVisibility.isFullyVisible(level, eye, target.move(-1, 0, 0)),
                    "Air above floor");
            fixture.set(wall, Blocks.GLASS);
            helper.assertFalse(
                    ExplosionVisibility.isFullyVisible(level, eye, target), "Glass blocks sight");
            helper.assertTrue(BlastGeometry.find(explosion, calculator) == null, "Breakable wall");
            helper.assertFalse(
                    BlastGeometry.canSkipAirRays(explosion, calculator), "Glass needs rays");
            fixture.set(wall, Blocks.WATER);
            helper.assertTrue(BlastGeometry.find(explosion, calculator) == null, "Fluid");
            helper.assertFalse(
                    ExplosionVisibility.isFullyVisible(level, eye, target), "Fluid needs raycast");
            fixture.set(wall, Blocks.MOVING_PISTON);
            helper.assertFalse(
                    ExplosionVisibility.isFullyVisible(level, eye, target), "Moving piston");
            helper.assertTrue(BlastGeometry.find(explosion, calculator) == null, "Dynamic shape");
            fixture.set(wall, Blocks.AIR);
            helper.assertTrue(
                    ExplosionVisibility.isFullyVisible(level, eye, target),
                    "Air after block update");
            helper.assertTrue(BlastGeometry.find(explosion, calculator) != null, "Wall removed");
            helper.assertTrue(
                    BlastGeometry.find(explosion, new ExplosionDamageCalculator()) == null,
                    "Custom calculator");
        }
        helper.succeed();
    }

    // Keep Minecraft's float conversions independent of the batched step table
    private static List<Vec3> vanillaSteps() {
        var steps = new ArrayList<Vec3>();
        for (int i = 0; i < 4096; i++) {
            int a = i >> 8;
            int b = i >> 4 & 15;
            int c = i & 15;
            if (Math.min(a, Math.min(b, c)) > 0 && Math.max(a, Math.max(b, c)) < 15) {
                continue;
            }
            double x = a / 15.0F * 2 - 1;
            double y = b / 15.0F * 2 - 1;
            double z = c / 15.0F * 2 - 1;
            double length = Math.sqrt(x * x + y * y + z * z);
            steps.add(new Vec3(x / length, y / length, z / length).scale(0.3F));
        }
        return steps;
    }

    private static List<BlockPos> reference(Vec3 center, RandomSource random, BlockPos... shields) {
        var hits = new HashSet<BlockPos>();
        var barriers = List.of(shields);
        for (var step : vanillaSteps()) {
            var point = center;
            for (float power = 4 * (0.7F + random.nextFloat() * 0.6F);
                    power > 0;
                    power -= 0.22500001F) {
                var cell = BlockPos.containing(point);
                if (barriers.contains(cell)) {
                    break;
                }
                hits.add(cell);
                point = point.add(step);
            }
        }
        return new ArrayList<>(hits);
    }
}
