package io.github.smolblackhole.takt.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.Vec3;

public final class HoneyItemSorterGameTests {
    private static final int FLOOR_Y = 1;
    private static final int WATER_Y = FLOOR_Y + 1;
    private static final int SOURCE_X = 1;
    private static final int SOURCE_Z = 0;
    private static final int CHANNEL_Z = 2;
    private static final int HONEY_Z = CHANNEL_Z + 1;
    private static final BlockPos LOCKED_HOPPER = new BlockPos(2, FLOOR_Y, HONEY_Z);
    private static final BlockPos RECEIVER_HOPPER = new BlockPos(4, FLOOR_Y, HONEY_Z);
    private static final BlockPos DOWNSTREAM_HOPPER = new BlockPos(5, FLOOR_Y, HONEY_Z);
    private static final BlockPos RECEIVER_CONTAINER = RECEIVER_HOPPER.below();
    // Water takes five ticks per cell to fill the inlet, turn and reach the receiver
    private static final int TICKS_TO_FILL_SORTER = 40;
    private static final int BLOCK_COUNT = 3;

    @GameTest(maxTicks = 240)
    public void waterAlignsAnItemWithTheHoneyEdgeAndFeedsTheReceiver(GameTestHelper helper) {
        buildSorter(helper);

        helper.runAfterDelay(TICKS_TO_FILL_SORTER, () -> verifyWaterAlignment(helper));
    }

    @GameTest(maxTicks = 400)
    public void hopperTransfersAllItemsAfterItsOutputContainerChanges(GameTestHelper helper) {
        buildSorter(helper);
        helper.setBlock(RECEIVER_CONTAINER, Blocks.BARREL);

        helper.runAfterDelay(TICKS_TO_FILL_SORTER, () -> waitForBufferedTransfer(helper));
    }

    private static void buildSorter(GameTestHelper helper) {
        // The inlet runs south first. That sideways flow presses the item against the honey
        for (int z = SOURCE_Z; z < CHANNEL_Z; z++) {
            helper.setBlock(SOURCE_X, FLOOR_Y, z, Blocks.PACKED_ICE);
            helper.setBlock(SOURCE_X - 1, WATER_Y, z, Blocks.STONE);
            helper.setBlock(SOURCE_X + 1, WATER_Y, z, Blocks.STONE);
        }
        helper.setBlock(SOURCE_X, WATER_Y, SOURCE_Z - 1, Blocks.STONE);
        helper.setBlock(SOURCE_X - 1, WATER_Y, CHANNEL_Z, Blocks.STONE);

        int channelEnd = DOWNSTREAM_HOPPER.getX();
        for (int x = SOURCE_X; x <= channelEnd; x++) {
            helper.setBlock(x, FLOOR_Y, CHANNEL_Z, Blocks.PACKED_ICE);
            helper.setBlock(x, WATER_Y, CHANNEL_Z - 1, Blocks.STONE);
            helper.setBlock(x, WATER_Y, HONEY_Z, Blocks.HONEY_BLOCK);
        }
        helper.setBlock(SOURCE_X, WATER_Y, CHANNEL_Z - 1, Blocks.AIR);
        helper.setBlock(channelEnd + 1, WATER_Y, CHANNEL_Z, Blocks.STONE);

        helper.setBlock(LOCKED_HOPPER.below(), Blocks.REDSTONE_BLOCK);
        helper.setBlock(LOCKED_HOPPER, Blocks.HOPPER);
        helper.setBlock(RECEIVER_HOPPER, Blocks.HOPPER);
        helper.setBlock(DOWNSTREAM_HOPPER, Blocks.HOPPER);
        helper.setBlock(SOURCE_X, WATER_Y, SOURCE_Z, Blocks.WATER);
    }

    private static void verifyWaterAlignment(GameTestHelper helper) {
        var channelAtReceiver = new BlockPos(RECEIVER_HOPPER.getX(), WATER_Y, CHANNEL_Z);
        helper.assertTrue(
                helper.getBlockState(channelAtReceiver).getFluidState().is(FluidTags.WATER),
                "Flow reached the receiver");
        helper.assertTrue(
                !helper.getBlockState(LOCKED_HOPPER).getValue(HopperBlock.ENABLED),
                "Redstone locks the upstream hopper");

        var drop = spawnDrop(helper, BLOCK_COUNT);

        var path = new PathObservation();
        int worldHoneyZ = helper.absolutePos(LOCKED_HOPPER.above()).getZ();
        helper.succeedWhen(
                () -> {
                    if (!drop.isRemoved()) {
                        var position = helper.relativeVec(drop.position());
                        // The item overlaps the hopper's column while its center stays in the water
                        if (position.x >= LOCKED_HOPPER.getX()
                                && position.x < RECEIVER_HOPPER.getX()
                                && position.z < HONEY_Z
                                && drop.getBoundingBox().maxZ > worldHoneyZ) {
                            path.alignedBeforeReceiver = true;
                        }
                    }
                    helper.assertTrue(
                            path.alignedBeforeReceiver,
                            "Flow carried the item along the honey edge into the locked hopper's column");
                    helper.assertValueEqual(
                            hopper(helper, RECEIVER_HOPPER).countItem(Items.NETHERRACK),
                            BLOCK_COUNT,
                            "Exactly one dropped stack reached the intended hopper");
                    helper.assertTrue(
                            hopper(helper, LOCKED_HOPPER).isEmpty(), "Locked hopper stayed empty");
                    helper.assertTrue(
                            hopper(helper, DOWNSTREAM_HOPPER).isEmpty(),
                            "Downstream hopper stayed empty");
                    helper.assertTrue(drop.isRemoved(), "The receiver collected the entity");
                });
    }

    private static void waitForBufferedTransfer(GameTestHelper helper) {
        int firstStackSize = 3;
        var firstDrop = spawnDrop(helper, firstStackSize);
        var barrel = helper.getBlockEntity(RECEIVER_CONTAINER, BarrelBlockEntity.class);
        helper.startSequence()
                .thenWaitUntil(
                        () -> {
                            var receiver = hopper(helper, RECEIVER_HOPPER);
                            helper.assertTrue(
                                    firstDrop.isRemoved(), "Hopper collected the first drop");
                            helper.assertValueEqual(
                                    barrel.countItem(Items.NETHERRACK),
                                    1,
                                    "Barrel received the first item");
                            helper.assertValueEqual(
                                    receiver.countItem(Items.NETHERRACK),
                                    firstStackSize - 1,
                                    "Hopper still holds the rest of the first stack");
                        })
                .thenExecute(() -> switchOutputDuringTransfer(helper, barrel, firstStackSize));
    }

    private static void switchOutputDuringTransfer(
            GameTestHelper helper, BarrelBlockEntity barrel, int firstStackSize) {
        int nextStackSize = 5;
        var nextDrop = spawnDrop(helper, nextStackSize);
        var start = nextDrop.position();
        helper.startSequence()
                .thenWaitUntil(
                        () -> {
                            var movement = nextDrop.position().subtract(start);
                            helper.assertTrue(
                                    !nextDrop.isRemoved() && movement.horizontalDistanceSqr() > 0,
                                    "The water is still carrying another drop into the sorter");
                        })
                .thenExecute(
                        () -> {
                            // Recover the delivered item before the barrel can drop it
                            var delivered = barrel.removeItem(0, firstStackSize);
                            helper.assertTrue(
                                    delivered.is(Items.NETHERRACK), "Recovered the delivered item");
                            helper.assertValueEqual(
                                    delivered.getCount(),
                                    1,
                                    "Swapped the output before the hopper drained");
                            helper.setBlock(RECEIVER_CONTAINER, Blocks.CHEST);
                            helper.assertTrue(
                                    barrel.isRemoved(), "The old output container is gone");
                        })
                .thenWaitUntil(
                        () -> {
                            var chest =
                                    helper.getBlockEntity(
                                            RECEIVER_CONTAINER, ChestBlockEntity.class);
                            helper.assertTrue(
                                    nextDrop.isRemoved(), "Hopper collected the next drop");
                            helper.assertValueEqual(
                                    chest.countItem(Items.NETHERRACK),
                                    firstStackSize - 1 + nextStackSize,
                                    "Chest received the buffered items and the second stack exactly once");
                            helper.assertTrue(
                                    hopper(helper, RECEIVER_HOPPER).isEmpty(),
                                    "Hopper drained into the chest");
                            helper.assertTrue(
                                    hopper(helper, LOCKED_HOPPER).isEmpty(),
                                    "Locked hopper stayed empty");
                            helper.assertTrue(
                                    hopper(helper, DOWNSTREAM_HOPPER).isEmpty(),
                                    "Other hopper stayed empty");
                            helper.assertEntityNotPresent(EntityTypes.ITEM);
                        })
                .thenSucceed();
    }

    private static ItemEntity spawnDrop(GameTestHelper helper, int count) {
        var start = new Vec3(SOURCE_X + 0.5, WATER_Y + 0.125, SOURCE_Z + 0.75);
        var drop = helper.spawnItem(Items.NETHERRACK, start);
        drop.setItem(new ItemStack(Items.NETHERRACK, count));
        drop.setDeltaMovement(Vec3.ZERO);
        return drop;
    }

    private static HopperBlockEntity hopper(GameTestHelper helper, BlockPos position) {
        return helper.getBlockEntity(position, HopperBlockEntity.class);
    }

    private static final class PathObservation {
        private boolean alignedBeforeReceiver;
    }
}
