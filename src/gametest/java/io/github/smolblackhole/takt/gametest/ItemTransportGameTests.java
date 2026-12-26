package io.github.smolblackhole.takt.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;

public final class ItemTransportGameTests {
    @GameTest(maxTicks = 200)
    public void waterCarriesDroppedBlockAcrossPackedIce(GameTestHelper helper) {
        var channel = IceChannel.straight(helper, new BlockPos(1, 1, 3), 5);
        channel.fill();
        new Transport(helper, channel).run();
    }

    private static final class Transport {
        private static final int FILL_TICKS = 35;
        private final GameTestHelper test;
        private final IceChannel channel;
        private ItemEntity drop;

        Transport(GameTestHelper test, IceChannel channel) {
            this.test = test;
            this.channel = channel;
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
            test.assertTrue(channel.waterReachedEnd(), "Water reached the end of the ice channel");
        }

        private void releaseDrop() {
            drop = channel.releaseNetherrack(1);
        }

        private void expectDropAtEnd() {
            var position = test.relativeVec(drop.position());
            test.assertTrue(
                    position.x >= channel.end().getX() - 1,
                    "Dropped block reached the far end of the channel");
            test.assertTrue(
                    !drop.isRemoved() && drop.getItem().is(Items.NETHERRACK),
                    "The dropped block remains available for collection");
        }
    }
}
