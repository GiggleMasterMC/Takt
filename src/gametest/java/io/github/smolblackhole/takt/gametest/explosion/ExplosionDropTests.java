package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.features.explosiondrops.DropList;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

public final class ExplosionDropTests {
    @GameTest
    public void leaveNoDropsAfterASingleStack(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var origin = fixture.origin();
            var block = origin.east();
            var area = new AABB(origin).inflate(3);
            fixture.set(block, Blocks.NETHERRACK);
            fixture.explode(fixture.charge(0, 0, 0), Explosion.BlockInteraction.DESTROY);
            var drops = level.getEntitiesOfClass(ItemEntity.class, area);
            try {
                helper.assertValueEqual(drops.size(), 1, "One dropped stack");
                var drop = drops.getFirst();
                helper.assertValueEqual(drop.blockPosition(), block, "Original block position");
                helper.assertTrue(drop.getItem().is(Items.NETHERRACK), "Netherrack drop");
                helper.assertValueEqual(drop.getItem().getCount(), 1, "One item");
            } finally {
                drops.forEach(ItemEntity::discard);
            }
            fixture.explode(fixture.charge(0, 0, 0), Explosion.BlockInteraction.DESTROY);
            helper.assertTrue(
                    level.getEntitiesOfClass(ItemEntity.class, area).isEmpty(),
                    "The next explosion has no drops");
        }
        helper.succeed();
    }

    @GameTest
    public void preservesSingleStackForSpawning(GameTestHelper helper) {
        var drops = new DropList();
        helper.assertFalse(drops.iterator().hasNext(), "Nothing to spawn before the first drop");
        helper.assertFalse(drops.candidates().hasNext(), "No candidates before the first drop");
        drops.add(() -> true);
        helper.assertFalse(drops.candidates().hasNext(), "Full stack has no space for merging");
        helper.assertTrue(drops.iterator().hasNext(), "Full stack remains in spawn order");
        helper.succeed();
    }

    @GameTest
    public void retainComponentsOrderAndOriginalPositions(GameTestHelper helper)
            throws ReflectiveOperationException {
        var append =
                ServerExplosion.class.getDeclaredMethod(
                        "addOrAppendStack", List.class, ItemStack.class, BlockPos.class);
        append.setAccessible(true);
        List<?> drops = new DropList();
        var named = new ItemStack(Items.NETHERRACK, 3);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Named"));
        append.invoke(null, drops, new ItemStack(Items.NETHERRACK, 16), BlockPos.ZERO);
        helper.assertValueEqual(drops.size(), 1, "First stack is collected");
        append.invoke(null, drops, named, BlockPos.ZERO.east());
        append.invoke(null, drops, new ItemStack(Items.NETHERRACK, 15), BlockPos.ZERO.west());
        append.invoke(null, drops, new ItemStack(Items.NETHERRACK, 2), BlockPos.ZERO.north());
        append.invoke(null, drops, named.copyWithCount(13), BlockPos.ZERO.south());
        helper.assertValueEqual(drops.size(), 4, "Collector count");
        var expected =
                List.of(
                        BlockPos.ZERO,
                        BlockPos.ZERO.east(),
                        BlockPos.ZERO.west(),
                        BlockPos.ZERO.north());
        var collector = drops.getFirst().getClass();
        var position = collector.getDeclaredField("pos");
        var item = collector.getDeclaredField("stack");
        position.setAccessible(true);
        item.setAccessible(true);
        if (DropList.Entry.class.isAssignableFrom(collector)) {
            var candidates = ((DropList) drops).candidates();
            helper.assertTrue(candidates.next() == drops.get(3), "First open stack");
            helper.assertFalse(candidates.hasNext(), "No further candidates");
        }
        for (int i = 0; i < drops.size(); i++) {
            Object drop = drops.get(i);
            var stack = (ItemStack) item.get(drop);
            helper.assertValueEqual(position.get(drop), expected.get(i), "Original drop location");
            helper.assertValueEqual(stack.getCount(), i == 3 ? 1 : 16, "Stack size");
            helper.assertValueEqual(stack.has(DataComponents.CUSTOM_NAME), i == 1, "Named stack");
        }
        helper.succeed();
    }

    @GameTest
    public void preserveDropsAcrossStackLimit(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var origin = fixture.origin();
            for (var pos :
                    BlockPos.betweenClosed(origin.offset(-1, -1, -1), origin.offset(1, 1, 1))) {
                fixture.set(pos, Blocks.NETHERRACK);
            }
            fixture.explode(fixture.charge(0, 0, 0), Explosion.BlockInteraction.DESTROY);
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
        }
        helper.succeed();
    }
}
