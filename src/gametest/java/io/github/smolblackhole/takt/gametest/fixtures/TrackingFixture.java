package io.github.smolblackhole.takt.gametest.fixtures;

import io.github.smolblackhole.takt.features.entitytracking.TrackingSection;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.PrimedTnt;

public final class TrackingFixture {
    private final PrimedTnt tnt;
    private SectionPos tracked;

    public TrackingFixture(GameTestHelper helper) {
        tnt = new PrimedTnt(helper.getLevel(), -16, 16, -16, null);
    }

    public boolean move(double x, double y, double z) {
        tnt.setPos(x, y, z);
        boolean reuse = TrackingSection.contains(tracked, tnt.blockPosition());
        if (!reuse) {
            tracked = SectionPos.of(tnt);
        }
        return reuse;
    }

    public SectionPos section() {
        return tracked;
    }
}
