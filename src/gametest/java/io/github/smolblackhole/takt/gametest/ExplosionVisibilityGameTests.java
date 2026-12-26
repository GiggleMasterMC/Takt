package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.explosionvisibility.ExplosionVisibility;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class ExplosionVisibilityGameTests {
    @GameTest
    public void preserveTntKnockback(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(BlockPos.ZERO);
        var center = Vec3.atCenterOf(origin.offset(0, 40, 0));
        var source = new PrimedTnt(level, center.x, center.y, center.z, null);
        var target = new PrimedTnt(level, center.x + 2, center.y, center.z, null);
        target.setDeltaMovement(Vec3.ZERO);
        helper.assertTrue(level.addFreshEntity(target), "Spawn TNT");
        try {
            var explosion =
                    new ServerExplosion(
                            level,
                            source,
                            null,
                            null,
                            center,
                            4,
                            false,
                            Explosion.BlockInteraction.KEEP);
            explosion.explode();
            helper.assertTrue(target.getDeltaMovement().equals(new Vec3(0.75, 0, 0)), "TNT push");
            helper.assertTrue(!target.isRemoved(), "TNT remains primed");
        } finally {
            target.discard();
        }
        helper.succeed();
    }

    @GameTest
    public void recheckTheSectionAfterBlockChanges(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(BlockPos.ZERO);
        var cell =
                new BlockPos(origin.getX() & ~15, (origin.getY() & ~15) + 32, origin.getZ() & ~15)
                        .offset(8, 8, 8);
        var center = Vec3.atCenterOf(cell);
        var target = new PrimedTnt(level, center.x + 3, center.y, center.z, null);
        helper.assertTrue(ExplosionVisibility.clearSection(level, center, target), "Open air");
        helper.assertTrue(ServerExplosion.getSeenPercent(center, target) == 1, "Full exposure");
        var obstacle = cell.east();
        var original = level.getBlockState(obstacle);
        try {
            level.setBlockAndUpdate(obstacle, Blocks.STONE.defaultBlockState());
            helper.assertFalse(
                    ExplosionVisibility.clearSection(level, center, target), "Block inserted");
            helper.assertTrue(ServerExplosion.getSeenPercent(center, target) < 1, "Blocked rays");
        } finally {
            level.setBlockAndUpdate(obstacle, original);
        }
        helper.assertTrue(ExplosionVisibility.clearSection(level, center, target), "Air restored");
        for (var side : Direction.values()) {
            var adjacent = center.relative(side, 9);
            helper.assertFalse(
                    ExplosionVisibility.clearSection(level, adjacent, target),
                    "Center outside " + side);
            target.setPos(adjacent);
            helper.assertFalse(
                    ExplosionVisibility.clearSection(level, center, target),
                    "Target outside " + side);
            target.setPos(center);
        }
        helper.succeed();
    }
}
