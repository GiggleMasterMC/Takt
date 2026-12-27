package io.github.smolblackhole.takt.gametest;

import java.util.ArrayDeque;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public final class MovementQueueGameTests {
    private static final int RECORD_LIMIT = 100;
    private static final Vec3 STEP = new Vec3(1.0 / 128, 0, 0);

    @GameTest
    public void growingQueueFoldsOldestMovesAndKeepsTheTail(GameTestHelper helper)
            throws ReflectiveOperationException {
        var drop = helper.spawnItem(Items.NETHERRACK, new Vec3(2.5, 2, 2.5));
        var field = Entity.class.getDeclaredField("movementThisTick");
        field.setAccessible(true);
        var queue = (ArrayDeque<?>) field.get(drop);
        var start = drop.position();
        for (int i = 0; i < RECORD_LIMIT; i++) {
            drop.move(MoverType.SELF, STEP);
        }
        helper.assertValueEqual(queue.size(), RECORD_LIMIT, "All moves fit before folding");
        var previousTail = queue.getLast();
        drop.move(MoverType.SELF, STEP);
        helper.assertValueEqual(queue.size(), RECORD_LIMIT, "The oldest two moves were folded");
        var folded = queue.getFirst();
        var from = folded.getClass().getDeclaredMethod("from");
        var to = folded.getClass().getDeclaredMethod("to");
        from.setAccessible(true);
        to.setAccessible(true);
        helper.assertValueEqual(from.invoke(folded), start, "The fold keeps the first origin");
        helper.assertValueEqual(
                to.invoke(folded), start.add(STEP.scale(2)), "The fold ends at move two");
        drop.removeLatestMovementRecording();
        helper.assertTrue(
                queue.getLast() == previousTail,
                "Removing the last move restores the previous tail");
        drop.tick();
        helper.assertTrue(queue.isEmpty(), "Block effects drain the folded movements");
        var next = drop.position();
        drop.move(MoverType.SELF, STEP);
        helper.assertValueEqual(queue.size(), 1, "Reuse the empty queue");
        helper.assertValueEqual(
                from.invoke(queue.getFirst()), next, "No origin from the previous tick");
        helper.succeed();
    }
}
