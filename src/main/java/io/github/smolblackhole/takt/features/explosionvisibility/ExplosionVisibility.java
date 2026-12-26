package io.github.smolblackhole.takt.features.explosionvisibility;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;

public final class ExplosionVisibility {
    // Vanilla extends the ray at both ends by 1e-7 of its length
    private static final double MARGIN = 1e-5;

    private ExplosionVisibility() {}

    public static boolean clearSection(ServerLevel level, Vec3 center, PrimedTnt target) {
        var box = target.getBoundingBox();
        int x = Mth.floor(center.x);
        int y = Mth.floor(center.y);
        int z = Mth.floor(center.z);
        if (!inside(x, center.x, box.minX, box.maxX)
                || !inside(y, center.y, box.minY, box.maxY)
                || !inside(z, center.z, box.minZ, box.maxZ)
                || level.isOutsideBuildHeight(y)) {
            return false;
        }
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        return chunk != null && chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir();
    }

    private static boolean inside(int coordinate, double center, double min, double max) {
        int start = coordinate & ~15;
        return center > start + MARGIN
                && center < start + 16 - MARGIN
                && min > start + MARGIN
                && max < start + 16 - MARGIN;
    }
}
