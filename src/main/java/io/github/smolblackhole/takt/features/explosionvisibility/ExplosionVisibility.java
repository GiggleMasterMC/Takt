package io.github.smolblackhole.takt.features.explosionvisibility;

import io.github.smolblackhole.takt.explosion.BlastGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionVisibility {
    // Vanilla extends the ray at both ends by 1e-7 of its length
    private static final double MARGIN = 1e-5;

    private ExplosionVisibility() {}

    public static boolean isFullyVisible(ServerLevel level, Vec3 center, AABB box) {
        if (clearSection(level, center, box)) {
            return true;
        }
        // Limit the live scan to a TNT-sized blast, including the sample endpoints
        var min =
                BlockPos.containing(
                        Math.min(center.x, box.minX) - MARGIN,
                        Math.min(center.y, box.minY) - MARGIN,
                        Math.min(center.z, box.minZ) - MARGIN);
        var max =
                BlockPos.containing(
                        Math.max(center.x, box.maxX) + MARGIN,
                        Math.max(center.y, box.maxY) + MARGIN,
                        Math.max(center.z, box.maxZ) + MARGIN);
        return max.getX() - min.getX() <= 9
                && max.getY() - min.getY() <= 9
                && max.getZ() - min.getZ() <= 9
                && BlastGeometry.isAir(level, min, max);
    }

    private static boolean clearSection(ServerLevel level, Vec3 center, AABB box) {
        int x = Mth.floor(center.x);
        int y = Mth.floor(center.y);
        int z = Mth.floor(center.z);
        if (!inside(x, center.x, box.minX, box.maxX)
                || !inside(y, center.y, box.minY, box.maxY)
                || !inside(z, center.z, box.minZ, box.maxZ)) {
            return false;
        }
        return BlastGeometry.emptySection(level, x, y, z);
    }

    private static boolean inside(int coordinate, double center, double min, double max) {
        int start = coordinate & ~15;
        return center > start + MARGIN
                && center < start + 16 - MARGIN
                && min > start + MARGIN
                && max < start + 16 - MARGIN;
    }
}
