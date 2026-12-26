package io.github.smolblackhole.takt.gametest.tracking;

import io.github.smolblackhole.takt.gametest.fixtures.TrackingFixture;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;

public final class EntityTrackingTests {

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
        helper.succeed();
    }
}
