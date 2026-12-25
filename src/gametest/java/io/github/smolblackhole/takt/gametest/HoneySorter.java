package io.github.smolblackhole.takt.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.Vec3;

final class HoneySorter {
    static final int FILL_TICKS = 40;
    static final BlockPos LOCKED = new BlockPos(2, 1, 3);
    static final BlockPos RECEIVER = new BlockPos(4, 1, 3);

    private static final BlockPos SOURCE = new BlockPos(1, 2, 0);
    private static final BlockPos BEND = new BlockPos(1, 2, 2);
    private static final BlockPos DOWNSTREAM = new BlockPos(5, 1, 3);
    private static final BlockPos OUTPUT = RECEIVER.below();

    private final GameTestHelper test;

    private HoneySorter(GameTestHelper test) {
        this.test = test;
    }

    static HoneySorter build(GameTestHelper test) {
        // The southbound inlet turns east at the open north side of the channel
        for (int z = SOURCE.getZ(); z < BEND.getZ(); z++) {
            var cell = new BlockPos(SOURCE.getX(), SOURCE.getY(), z);
            test.setBlock(cell.below(), Blocks.PACKED_ICE);
            test.setBlock(cell.west(), Blocks.STONE);
            test.setBlock(cell.east(), Blocks.STONE);
        }
        test.setBlock(SOURCE.north(), Blocks.STONE);
        IceChannel.buildEastbound(test, BEND, DOWNSTREAM.getX(), Blocks.HONEY_BLOCK);

        test.setBlock(LOCKED.below(), Blocks.REDSTONE_BLOCK);
        test.setBlock(LOCKED, Blocks.HOPPER);
        test.setBlock(RECEIVER, Blocks.HOPPER);
        test.setBlock(DOWNSTREAM, Blocks.HOPPER);
        test.setBlock(SOURCE, Blocks.WATER);
        return new HoneySorter(test);
    }

    boolean waterReachedReceiver() {
        var cell = new BlockPos(RECEIVER.getX(), BEND.getY(), BEND.getZ());
        return test.getBlockState(cell).getFluidState().is(FluidTags.WATER);
    }

    boolean upstreamIsLocked() {
        return !test.getBlockState(LOCKED).getValue(HopperBlock.ENABLED);
    }

    ItemEntity releaseNetherrack(int count) {
        var start = Vec3.atLowerCornerOf(SOURCE).add(0.5, 0.125, 0.75);
        return IceChannel.dropNetherrack(test, start, count);
    }

    BarrelBlockEntity installBarrel() {
        test.setBlock(OUTPUT, Blocks.BARREL);
        return test.getBlockEntity(OUTPUT, BarrelBlockEntity.class);
    }

    ChestBlockEntity replaceBarrelWithChest() {
        test.setBlock(OUTPUT, Blocks.CHEST);
        return test.getBlockEntity(OUTPUT, ChestBlockEntity.class);
    }

    HopperBlockEntity locked() {
        return test.getBlockEntity(LOCKED, HopperBlockEntity.class);
    }

    HopperBlockEntity receiver() {
        return test.getBlockEntity(RECEIVER, HopperBlockEntity.class);
    }

    HopperBlockEntity downstream() {
        return test.getBlockEntity(DOWNSTREAM, HopperBlockEntity.class);
    }
}
