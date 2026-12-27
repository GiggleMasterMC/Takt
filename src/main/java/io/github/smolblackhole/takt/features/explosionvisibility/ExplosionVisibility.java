package io.github.smolblackhole.takt.features.explosionvisibility;

import io.github.smolblackhole.takt.explosion.BlastGeometry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionVisibility {
    // Vanilla extends the ray at both ends by 1e-7 of its length
    private static final double MARGIN = 1e-5;

    private ExplosionVisibility() {}

    public static boolean isFullyVisible(ServerLevel level, Vec3 center, AABB box) {
        // Limit the live scan to a TNT-sized blast, including the sample endpoints
        int minX = Mth.floor(Math.min(center.x, box.minX) - MARGIN);
        int minY = Mth.floor(Math.min(center.y, box.minY) - MARGIN);
        int minZ = Mth.floor(Math.min(center.z, box.minZ) - MARGIN);
        int maxX = Mth.floor(Math.max(center.x, box.maxX) + MARGIN);
        int maxY = Mth.floor(Math.max(center.y, box.maxY) + MARGIN);
        int maxZ = Mth.floor(Math.max(center.z, box.maxZ) + MARGIN);
        return maxX - minX <= 9
                && maxY - minY <= 9
                && maxZ - minZ <= 9
                && BlastGeometry.isAir(level, minX, minY, minZ, maxX, maxY, maxZ);
    }
}
