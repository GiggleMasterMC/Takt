package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.explosionrays.BlastSpace;
import io.github.smolblackhole.takt.features.explosionrays.TntRays;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class TntRayGameTests {

    @GameTest
    public void preserveAirOrderAndRandomDraws(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = testCell(helper);
        var center = Vec3.atBottomCenterOf(origin);
        var tnt = new PrimedTnt(level, center.x, center.y, center.z, null);
        var calculator = new EntityBasedExplosionDamageCalculator(tnt);
        var explosion =
                new ServerExplosion(
                        level,
                        tnt,
                        null,
                        calculator,
                        center,
                        4,
                        false,
                        Explosion.BlockInteraction.KEEP);
        var floor = origin.below();
        var wall = origin.east(2);
        var floorState = level.getBlockState(floor);
        var wallState = level.getBlockState(wall);
        try {
            level.setBlockAndUpdate(floor, Blocks.OBSIDIAN.defaultBlockState());
            level.setBlockAndUpdate(wall, Blocks.BEDROCK.defaultBlockState());
            var space = BlastSpace.find(explosion, calculator);
            helper.assertTrue(space != null, "Air with two shield blocks");
            for (long seed : new long[] {0, 17, 187235}) {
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
            level.setBlockAndUpdate(wall, Blocks.GLASS.defaultBlockState());
            helper.assertTrue(BlastSpace.find(explosion, calculator) == null, "Breakable wall");
            level.setBlockAndUpdate(wall, Blocks.WATER.defaultBlockState());
            helper.assertTrue(BlastSpace.find(explosion, calculator) == null, "Fluid");
            level.setBlockAndUpdate(wall, wallState);
            helper.assertTrue(BlastSpace.find(explosion, calculator) != null, "Wall removed");
            helper.assertTrue(
                    BlastSpace.find(explosion, new ExplosionDamageCalculator()) == null,
                    "Custom calculator");
        } finally {
            level.setBlockAndUpdate(floor, floorState);
            level.setBlockAndUpdate(wall, wallState);
        }
        helper.succeed();
    }

    private static BlockPos testCell(GameTestHelper helper) {
        var origin = helper.absolutePos(BlockPos.ZERO);
        return new BlockPos(
                (origin.getX() & ~15) + 8, (origin.getY() & ~15) + 80, (origin.getZ() & ~15) + 8);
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
