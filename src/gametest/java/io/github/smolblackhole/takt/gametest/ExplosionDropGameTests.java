package io.github.smolblackhole.takt.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionDropGameTests {
    @GameTest
    public void preserveDropsAcrossStackLimit(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(BlockPos.ZERO).above(40);
        var center = Vec3.atCenterOf(origin);
        var source = new PrimedTnt(level, center.x, center.y, center.z, null);
        for (var pos : BlockPos.betweenClosed(origin.offset(-1, -1, -1), origin.offset(1, 1, 1))) {
            level.setBlockAndUpdate(pos, Blocks.NETHERRACK.defaultBlockState());
        }
        var blast =
                new ServerExplosion(
                        level,
                        source,
                        null,
                        null,
                        center,
                        4,
                        false,
                        Explosion.BlockInteraction.DESTROY);
        blast.explode();
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(origin).inflate(3));
        try {
            helper.assertValueEqual(drops.size(), 2, "Combined stacks");
            int total = 0;
            for (var drop : drops) {
                var stack = drop.getItem();
                helper.assertTrue(stack.is(Items.NETHERRACK), "Netherrack drop");
                helper.assertTrue(stack.getCount() <= 16, "Explosion stack limit");
                total += stack.getCount();
            }
            helper.assertValueEqual(total, 27, "All blocks dropped");
        } finally {
            drops.forEach(ItemEntity::discard);
        }
        helper.succeed();
    }
}
