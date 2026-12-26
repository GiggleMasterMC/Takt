package io.github.smolblackhole.takt.features.entitytracking;

import net.minecraft.core.SectionPos;
import net.minecraft.world.level.entity.EntityAccess;
import org.jetbrains.annotations.Nullable;

public final class TrackingSection {

    private TrackingSection() {}

    public static boolean contains(@Nullable SectionPos tracked, EntityAccess entity) {
        if (tracked == null) {
            return false;
        }
        var pos = entity.blockPosition();
        return tracked.x() == SectionPos.blockToSectionCoord(pos.getX())
                && tracked.y() == SectionPos.blockToSectionCoord(pos.getY())
                && tracked.z() == SectionPos.blockToSectionCoord(pos.getZ());
    }
}
