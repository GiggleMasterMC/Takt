package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.explosion.BlastGeometry;
import io.github.smolblackhole.takt.features.explosionrays.TntRays;
import io.github.smolblackhole.takt.features.explosionvisibility.ExplosionVisibility;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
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
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionRayTests {
    private static final long[] SEEDS = {0, 17, 187235};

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

                // The Lithium adapter wraps the call in explode(), outside the ray loop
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
                var expected = reference(center, floor, wall, vanilla);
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
                    reference(point, corner.below(), corner.east(2), RandomSource.create(17));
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

    // Keep the original float conversions and HashSet insertion order independent of the step table
    private static List<BlockPos> reference(
            Vec3 center, BlockPos floor, BlockPos wall, RandomSource random) {
        var hits = new HashSet<BlockPos>();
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
            var step = new Vec3(x / length, y / length, z / length).scale(0.3F);
            var point = center;
            for (float power = 4 * (0.7F + random.nextFloat() * 0.6F);
                    power > 0;
                    power -= 0.22500001F) {
                var cell = BlockPos.containing(point);
                if (cell.equals(floor) || cell.equals(wall)) {
                    break;
                }
                hits.add(cell);
                point = point.add(step);
            }
        }
        return new ArrayList<>(hits);
    }
}
