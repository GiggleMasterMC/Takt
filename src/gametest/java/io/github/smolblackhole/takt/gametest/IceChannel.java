package io.github.smolblackhole.takt.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

record IceChannel(GameTestHelper test, BlockPos source, BlockPos end) {
    static IceChannel straight(GameTestHelper test, BlockPos source, int length) {
        var end = source.east(length);
        buildEastbound(test, source, end.getX(), Blocks.STONE);
        test.setBlock(source.north(), Blocks.STONE);
        return new IceChannel(test, source, end);
    }

    void fill() {
        test.setBlock(source, Blocks.WATER);
    }

    boolean waterReachedEnd() {
        return test.getBlockState(end).getFluidState().is(FluidTags.WATER);
    }

    ItemEntity releaseNetherrack(int count) {
        var start = Vec3.atLowerCornerOf(source).add(0.75, 0.125, 0.5);
        return dropNetherrack(test, start, count);
    }

    static BlockPos interiorCell(GameTestHelper helper) {
        var origin = helper.absolutePos(BlockPos.ZERO);
        return new BlockPos(localCell(origin.getX()), 1, localCell(origin.getZ()));
    }

    private static int localCell(int origin) {
        int local = (origin + 2) & 15;
        if (local == 0) {
            return 3;
        }
        return local == 15 ? 1 : 2;
    }

    static void buildEastbound(GameTestHelper helper, BlockPos start, int endX, Block southWall) {
        for (int x = start.getX(); x <= endX; x++) {
            var cell = new BlockPos(x, start.getY(), start.getZ());
            helper.setBlock(cell.below(), Blocks.PACKED_ICE);
            if (x != start.getX()) {
                helper.setBlock(cell.north(), Blocks.STONE);
            }
            helper.setBlock(cell.south(), southWall);
        }
        helper.setBlock(start.west(), Blocks.STONE);
        helper.setBlock(new BlockPos(endX + 1, start.getY(), start.getZ()), Blocks.STONE);
    }

    static ItemEntity dropNetherrack(GameTestHelper helper, Vec3 start, int count) {
        var drop = helper.spawnItem(Items.NETHERRACK, start);
        drop.setItem(new ItemStack(Items.NETHERRACK, count));
        drop.setDeltaMovement(Vec3.ZERO);
        return drop;
    }
}
