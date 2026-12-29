package io.github.smolblackhole.takt.features.tnt;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;

public final class ExplosionVisibility {
    // Vanilla extends the ray at both ends by 1e-7 of its length
    private static final double MARGIN = 1e-5;

    private ExplosionVisibility() {}

    public static boolean canSkipRaycast(ServerLevel level, Vec3 center, Entity target) {
        var box = target.getBoundingBox();
        int y = Mth.floor(box.minY);
        if (box.minY != y
                || center.y <= y + MARGIN
                || center.y >= y + 1 - MARGIN
                || box.maxY >= y + 1 - MARGIN) {
            return isFullyVisible(level, center, box);
        }
        int x = Mth.floor(center.x);
        int z = Mth.floor(center.z);
        if (!insideCell(x, center.x, box.minX, box.maxX)
                || !insideCell(z, center.z, box.minZ, box.maxZ)) {
            return isFullyVisible(level, center, box);
        }

        // Only the ray margin reaches the floor. The bottom samples point up from its top face
        var floor = new BlockPos(x, y - 1, z);
        if (!level.isInWorldBounds(floor) || level.isOutsideBuildHeight(y)) return false;
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null || !chunk.getBlockState(floor.above()).isAir()) return false;
        var state = chunk.getBlockState(floor);
        return state.isAir()
                || (!state.getBlock().hasDynamicShape()
                        && ClipContext.Block.COLLIDER.get(
                                        state, level, floor, CollisionContext.of(target))
                                == Shapes.block());
    }

    private static boolean insideCell(int cell, double center, double min, double max) {
        // Vanilla's horizontal sample offset stays inside the box for widths of at least half a
        // block
        return max - min >= 0.5
                && Math.min(center, min) > cell + MARGIN
                && Math.max(center, max) < cell + 1 - MARGIN;
    }

    public static boolean isFullyVisible(ServerLevel level, Vec3 center, AABB box) {
        // The horizontal sampling offset is measured in blocks. On narrow boxes the last
        // sample can start in a cell beyond maxX or maxZ
        if (box.maxX - box.minX < 0.5 || box.maxZ - box.minZ < 0.5) {
            return false;
        }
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
