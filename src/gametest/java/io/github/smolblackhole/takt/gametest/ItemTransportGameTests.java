package io.github.smolblackhole.takt.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class ItemTransportGameTests {
    @GameTest(maxTicks = 200)
    public void waterCarriesDroppedBlockAcrossPackedIce(GameTestHelper helper) {
        int sourceX = 1;
        int lastIceX = 6;
        int iceY = 0;
        int waterY = iceY + 1;
        int channelZ = 3;
        for (int x = sourceX; x <= lastIceX; x++) {
            helper.setBlock(x, iceY, channelZ, Blocks.PACKED_ICE);
            helper.setBlock(x, waterY, channelZ - 1, Blocks.STONE);
            helper.setBlock(x, waterY, channelZ + 1, Blocks.STONE);
        }
        helper.setBlock(sourceX - 1, waterY, channelZ, Blocks.STONE);
        helper.setBlock(lastIceX + 1, waterY, channelZ, Blocks.STONE);
        helper.setBlock(sourceX, waterY, channelZ, Blocks.WATER);

        // Water advances one cell per fluid tick. Wait for the channel to fill before adding a drop
        int ticksToFillChannel = 35;
        helper.runAfterDelay(
                ticksToFillChannel,
                () -> {
                    var end = new BlockPos(lastIceX, waterY, channelZ);
                    helper.assertTrue(
                            helper.getBlockState(end).getFluidState().is(FluidTags.WATER),
                            "Water reached the end of the ice channel");
                    // Spawn still inside the source. Only the water can push the item downstream
                    var start = new Vec3(sourceX + 0.75, waterY + 0.125, channelZ + 0.5);
                    var drop = helper.spawnItem(Items.NETHERRACK, start);
                    drop.setDeltaMovement(Vec3.ZERO);
                    helper.succeedWhen(
                            () -> {
                                var position = helper.relativeVec(drop.position());
                                helper.assertTrue(
                                        position.x >= lastIceX - 1,
                                        "Dropped block reached the far end of the channel");
                                helper.assertTrue(
                                        !drop.isRemoved() && drop.getItem().is(Items.NETHERRACK),
                                        "The dropped block remains available for collection");
                            });
                });
    }
}
