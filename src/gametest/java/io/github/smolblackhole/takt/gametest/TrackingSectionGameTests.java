package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.entitytracking.TrackingSection;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.PrimedTnt;

public final class TrackingSectionGameTests {

    @GameTest
    public void recheckAllThreeSectionBoundaries(GameTestHelper helper) {
        var tnt = new PrimedTnt(helper.getLevel(), -16, 16, -16, null);
        var original = SectionPos.of(tnt);
        helper.assertFalse(TrackingSection.contains(null, tnt), "Untracked");
        tnt.setPos(-0.01, 31.99, -0.01);
        helper.assertTrue(TrackingSection.contains(original, tnt), "Same section");
        tnt.setPos(-16.01, 16, -16);
        helper.assertFalse(TrackingSection.contains(original, tnt), "West");
        tnt.setPos(-16, 32, -16);
        helper.assertFalse(TrackingSection.contains(original, tnt), "Up");
        tnt.setPos(-16, 16, 0);
        helper.assertFalse(TrackingSection.contains(original, tnt), "South");
        helper.succeed();
    }
}
