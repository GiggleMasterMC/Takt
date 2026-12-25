package io.github.smolblackhole.takt.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;

public final class HoneyItemSorterGameTests {
    @GameTest(maxTicks = 240)
    public void waterAlignsAnItemWithTheHoneyEdgeAndFeedsTheReceiver(GameTestHelper helper) {
        new Alignment(helper).run();
    }

    @GameTest(maxTicks = 400)
    public void hopperTransfersAllItemsAfterItsOutputContainerChanges(GameTestHelper helper) {
        new OutputChange(helper).run();
    }

    @GameTest(maxTicks = 240)
    public void overflowReachesNextHopperWhenReceiverFillsMidStack(GameTestHelper helper) {
        new Overflow(helper).run();
    }

    private static int count(Container container) {
        return container.countItem(Items.NETHERRACK);
    }

    private static final class Alignment {
        private static final int STACK_SIZE = 3;
        private final GameTestHelper test;
        private final HoneySorter sorter;
        private ItemEntity drop;

        Alignment(GameTestHelper test) {
            this.test = test;
            sorter = HoneySorter.build(test);
        }

        void run() {
            test.startSequence()
                    .thenIdle(HoneySorter.FILL_TICKS)
                    .thenWaitUntil(this::expectReady)
                    .thenExecute(this::releaseStack)
                    .thenWaitUntil(this::expectOverlap)
                    .thenWaitUntil(this::expectCollection)
                    .thenSucceed();
        }

        private void expectReady() {
            test.assertTrue(sorter.waterReachedReceiver(), "Water reached the receiver");
            test.assertTrue(sorter.upstreamIsLocked(), "Redstone locked the upstream hopper");
        }

        private void releaseStack() {
            drop = sorter.releaseNetherrack(STACK_SIZE);
        }

        private void expectOverlap() {
            var position = test.relativeVec(drop.position());
            int honeyZ = HoneySorter.LOCKED.getZ();
            int worldHoneyZ = test.absolutePos(HoneySorter.LOCKED).getZ();
            test.assertTrue(
                    !drop.isRemoved()
                            && position.x >= HoneySorter.LOCKED.getX()
                            && position.x < HoneySorter.RECEIVER.getX()
                            && position.z < honeyZ
                            && drop.getBoundingBox().maxZ > worldHoneyZ,
                    "Drop overlaps the locked hopper while its center stays in the water");
        }

        private void expectCollection() {
            test.assertValueEqual(
                    count(sorter.receiver()), STACK_SIZE, "Receiver collected the full stack");
            test.assertTrue(sorter.locked().isEmpty(), "Locked hopper stayed empty");
            test.assertTrue(sorter.downstream().isEmpty(), "Downstream hopper stayed empty");
            test.assertTrue(drop.isRemoved(), "The receiver collected the entity");
        }
    }

    private static final class Overflow {
        private static final int STACK_SIZE = 3;
        private final GameTestHelper test;
        private final HoneySorter sorter;
        private final int fullCount;
        private ItemEntity drop;

        Overflow(GameTestHelper test) {
            this.test = test;
            sorter = HoneySorter.build(test);
            var receiver = sorter.receiver();
            int capacity = Items.NETHERRACK.getDefaultMaxStackSize();
            for (int slot = 0; slot < receiver.getContainerSize(); slot++) {
                receiver.setItem(slot, new ItemStack(Items.NETHERRACK, capacity));
            }
            fullCount = count(receiver);
            receiver.getItem(0).shrink(1);
        }

        void run() {
            test.startSequence()
                    .thenIdle(HoneySorter.FILL_TICKS)
                    .thenWaitUntil(this::expectReady)
                    .thenExecute(this::releaseStack)
                    .thenWaitUntil(this::expectSplit)
                    .thenSucceed();
        }

        private void expectReady() {
            test.assertValueEqual(
                    count(sorter.receiver()),
                    fullCount - 1,
                    "Exactly one block fits in the receiver");
        }

        private void releaseStack() {
            drop = sorter.releaseNetherrack(STACK_SIZE);
        }

        private void expectSplit() {
            test.assertValueEqual(
                    count(sorter.receiver()), fullCount, "Receiver took the first block");
            test.assertValueEqual(
                    count(sorter.downstream()),
                    STACK_SIZE - 1,
                    "Downstream hopper took the overflow");
            test.assertTrue(sorter.locked().isEmpty(), "Locked hopper stayed empty");
            test.assertTrue(drop.isRemoved(), "No items left in the channel");
            test.assertEntityNotPresent(EntityTypes.ITEM);
        }
    }

    private static final class OutputChange {
        private static final int FIRST_STACK = 3;
        private static final int SECOND_STACK = 5;
        private static final int DELIVERED_TO_BARREL = 1;
        private static final int BUFFERED = FIRST_STACK - DELIVERED_TO_BARREL;

        private final GameTestHelper test;
        private final HoneySorter sorter;
        private final BarrelBlockEntity barrel;

        private ItemEntity firstDrop;
        private ItemEntity secondDrop;
        private Vec3 secondStart;
        private ItemStack recovered;
        private ChestBlockEntity chest;

        OutputChange(GameTestHelper test) {
            this.test = test;
            sorter = HoneySorter.build(test);
            barrel = sorter.installBarrel();
        }

        void run() {
            test.startSequence()
                    .thenIdle(HoneySorter.FILL_TICKS)
                    .thenWaitUntil(this::expectReady)
                    .thenExecute(this::releaseFirstStack)
                    .thenWaitUntil(this::expectBufferedItems)
                    .thenExecute(this::releaseSecondStack)
                    .thenWaitUntil(this::expectSecondStackMoving)
                    .thenExecute(this::replaceBarrel)
                    .thenWaitUntil(this::expectTransferComplete)
                    .thenSucceed();
        }

        private void expectReady() {
            test.assertTrue(sorter.waterReachedReceiver(), "Water reached the receiver");
            test.assertTrue(sorter.upstreamIsLocked(), "Redstone locked the upstream hopper");
        }

        private void releaseFirstStack() {
            firstDrop = sorter.releaseNetherrack(FIRST_STACK);
        }

        private void expectBufferedItems() {
            test.assertTrue(firstDrop.isRemoved(), "Receiver collected the first stack");
            test.assertValueEqual(count(barrel), DELIVERED_TO_BARREL, "One block in the barrel");
            test.assertValueEqual(count(sorter.receiver()), BUFFERED, "Two blocks buffered");
        }

        private void releaseSecondStack() {
            secondDrop = sorter.releaseNetherrack(SECOND_STACK);
            secondStart = secondDrop.position();
        }

        private void expectSecondStackMoving() {
            test.assertFalse(secondDrop.isRemoved(), "Second stack is still in the channel");
            var movement = secondDrop.position().subtract(secondStart);
            test.assertTrue(movement.horizontalDistanceSqr() > 0, "Water moved the second stack");
        }

        private void replaceBarrel() {
            // The hopper may have advanced while the second stack started moving
            expectBufferedItems();
            test.assertValueEqual(
                    secondDrop.getItem().getCount(), SECOND_STACK, "Intact second stack");

            recovered = barrel.removeItem(0, FIRST_STACK);
            test.assertTrue(recovered.is(Items.NETHERRACK), "Recovered netherrack");
            test.assertValueEqual(recovered.getCount(), DELIVERED_TO_BARREL, "Recovered one block");
            test.assertTrue(barrel.isEmpty(), "Barrel is empty before removal");

            chest = sorter.replaceBarrelWithChest();
            test.assertTrue(barrel.isRemoved(), "Old barrel was removed");
            test.assertTrue(chest.isEmpty(), "New chest starts empty");
            test.assertValueEqual(count(sorter.receiver()), BUFFERED, "Swap preserved the buffer");
        }

        private void expectTransferComplete() {
            test.assertTrue(secondDrop.isRemoved(), "Receiver collected the second stack");
            test.assertTrue(chest != null, "Output was replaced");
            test.assertValueEqual(
                    count(chest), BUFFERED + SECOND_STACK, "Chest received seven blocks");
            test.assertValueEqual(
                    count(chest) + recovered.getCount(),
                    FIRST_STACK + SECOND_STACK,
                    "All eight blocks accounted for");
            test.assertTrue(sorter.receiver().isEmpty(), "Receiver drained");
            test.assertTrue(sorter.locked().isEmpty(), "Locked hopper stayed empty");
            test.assertTrue(sorter.downstream().isEmpty(), "Downstream hopper stayed empty");
            test.assertEntityNotPresent(EntityTypes.ITEM);
        }
    }
}
