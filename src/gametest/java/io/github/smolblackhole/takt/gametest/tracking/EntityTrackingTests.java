package io.github.smolblackhole.takt.gametest.tracking;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.TrackingFixture;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public final class EntityTrackingTests {
    private static BlockPos watchedPosition;

    @GameTest(maxTicks = 20)
    public void reuseSectionDuringTrackerTick(GameTestHelper helper) {
        var item = helper.spawnItem(Items.NETHERRACK, 1.5F, 1, 1.5F);
        item.setNoGravity(true);
        item.setDeltaMovement(Vec3.ZERO);
        watchedPosition = item.blockPosition();
        helper.succeedWhen(
                () -> {
                    helper.assertTrue(watchedPosition == null, "Tracker reused the item's section");
                    item.discard();
                });
    }

    public static void onReuse(BlockPos pos) {
        // Both adapters pass the entity's own BlockPos. Ignore other entities in the same cell
        if (watchedPosition != pos) {
            return;
        }
        var owner =
                GameTestPaths.enabled("integration.vmp")
                        ? "com.ishland.vmp.common.playerwatching.NearbyEntityTracking"
                        : "net.minecraft.server.level.ChunkMap";
        if (StackWalker.getInstance()
                .walk(frames -> frames.anyMatch(frame -> frame.getClassName().equals(owner)))) {
            watchedPosition = null;
        }
    }

    @GameTest
    public void recheckAllThreeSectionBoundaries(GameTestHelper helper) {
        var tracking = new TrackingFixture(helper);
        helper.assertFalse(tracking.move(-16, 16, -16), "Untracked");
        var original = tracking.section();
        helper.assertTrue(tracking.move(-0.01, 31.99, -0.01), "Same section");
        helper.assertTrue(original == tracking.section(), "Section instance reused");
        helper.assertFalse(tracking.move(-16.01, 16, -16), "West");
        helper.assertFalse(tracking.move(-16, 16, -16), "East");
        helper.assertFalse(tracking.move(-16, 32, -16), "Up");
        helper.assertFalse(tracking.move(-16, 32, 0), "South");
        helper.assertValueEqual(tracking.section(), SectionPos.of(-1, 2, 0), "Final section");
        helper.assertFalse(tracking.move(4096, -0.01, -4096.01), "Teleport across all three axes");
        helper.assertValueEqual(
                tracking.section(), SectionPos.of(256, -1, -257), "Signed destination");
        helper.assertTrue(tracking.move(4111, -16, -4112), "Reuse the destination at its edges");
        helper.succeed();
    }
}
