package io.github.smolblackhole.takt.features.entitytracking;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.jetbrains.annotations.Nullable;

public final class TrackingSection {

    private TrackingSection() {}

    public static boolean contains(@Nullable SectionPos tracked, BlockPos pos) {
        if (tracked == null) {
            return false;
        }
        return tracked.x() == SectionPos.blockToSectionCoord(pos.getX())
                && tracked.y() == SectionPos.blockToSectionCoord(pos.getY())
                && tracked.z() == SectionPos.blockToSectionCoord(pos.getZ());
    }
}
