package io.github.smolblackhole.takt.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class ItemTransportGameTests {
    @GameTest(maxTicks = 200)
    public void waterCarriesDroppedBlockAcrossPackedIce(GameTestHelper helper) {
        var source = new BlockPos(1, 1, 3);
        var end = new BlockPos(6, 1, 3);
        IceChannel.buildEastbound(helper, source, end.getX(), Blocks.STONE);
        helper.setBlock(source.north(), Blocks.STONE);
        helper.setBlock(source, Blocks.WATER);

        new Transport(helper, source, end).run();
    }

    private static final class Transport {
        private static final int FILL_TICKS = 35;
        private final GameTestHelper test;
        private final BlockPos source;
        private final BlockPos end;
        private ItemEntity drop;

        Transport(GameTestHelper test, BlockPos source, BlockPos end) {
            this.test = test;
            this.source = source;
            this.end = end;
        }

        void run() {
            test.startSequence()
                    .thenIdle(FILL_TICKS)
                    .thenWaitUntil(this::expectReady)
                    .thenExecute(this::releaseDrop)
                    .thenWaitUntil(this::expectDropAtEnd)
                    .thenSucceed();
        }

        private void expectReady() {
            test.assertTrue(
                    test.getBlockState(end).getFluidState().is(FluidTags.WATER),
                    "Water reached the end of the ice channel");
        }

        private void releaseDrop() {
            var start = Vec3.atLowerCornerOf(source).add(0.75, 0.125, 0.5);
            drop = IceChannel.dropNetherrack(test, start, 1);
        }

        private void expectDropAtEnd() {
            var position = test.relativeVec(drop.position());
            test.assertTrue(
                    position.x >= end.getX() - 1,
                    "Dropped block reached the far end of the channel");
            test.assertTrue(
                    !drop.isRemoved() && drop.getItem().is(Items.NETHERRACK),
                    "The dropped block remains available for collection");
        }
    }
}
