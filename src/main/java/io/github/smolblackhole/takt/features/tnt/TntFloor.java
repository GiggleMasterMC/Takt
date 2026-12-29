package io.github.smolblackhole.takt.features.tnt;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;

public final class TntFloor {
    private static final double EPSILON = 1.0E-7;
    private static final int MAX_SPAN = 256;
    private static final int MIN_AREA = 16;

    private TntFloor() {}

    // Resolve Y against the original footprint. The horizontal axes then stay above the floor
    public static AABB blockSweep(Entity entity, AABB box, Level world, AABB query) {
        if (entity == null
                || entity.getClass() != PrimedTnt.class
                || query.getClass() != AABB.class
                || !(world instanceof ServerLevel level)
                || entity.level() != level
                || box != entity.getBoundingBox()) return query;
        int y = Mth.floor(box.minY);
        if (!crossesFloor(box, query, y) || !level.getServer().isSameThread()) return query;

        var pos = entity.blockPosition().below();
        if (pos.getY() != y - 1
                || level.isOutsideBuildHeight(pos.getY())
                || box.minX >= pos.getX() + 1 - EPSILON
                || box.maxX <= pos.getX() + EPSILON
                || box.minZ >= pos.getZ() + 1 - EPSILON
                || box.maxZ <= pos.getZ() + EPSILON) return query;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return query;
        var state = chunk.getBlockState(pos);
        if (state.isAir()
                || state.getBlock().hasDynamicShape()
                || CollisionContext.of(entity).getCollisionShape(state, level, pos)
                        != Shapes.block()
                || !clearAbove(level, query, y)) return query;

        return new AABB(box.minX, query.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    // Keep short moves on the ordinary path and bound the work of checking a long sweep
    private static boolean crossesFloor(AABB box, AABB query, int y) {
        return box.getClass() == AABB.class
                && query.maxY == box.maxY
                && box.minY > y + EPSILON
                && query.minY < y - EPSILON
                && query.getXsize() * query.getZsize() >= MIN_AREA
                && query.getXsize() <= MAX_SPAN
                && query.getZsize() <= MAX_SPAN
                && query.minX <= box.minX
                && query.maxX >= box.maxX
                && query.minZ <= box.minZ
                && query.maxZ >= box.maxZ;
    }

    private static boolean clearAbove(ServerLevel level, AABB query, int y) {
        int left = Mth.floor(query.minX - EPSILON) - 1;
        int right = Mth.floor(query.maxX + EPSILON) + 1;
        int near = Mth.floor(query.minZ - EPSILON) - 1;
        int far = Mth.floor(query.maxZ + EPSILON) + 1;
        int top = Mth.floor(query.maxY + EPSILON) + 1;
        if (!BlastGeometry.isAir(level, left, y, near, right, top, far)) return false;
        // A fence or a moving piston below the clear cells can still reach into the path
        for (int cx = left >> 4; cx <= right >> 4; cx++) {
            for (int cz = near >> 4; cz <= far >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return false;
                var section = chunk.getSection(chunk.getSectionIndex(y - 1));
                if (!section.hasOnlyAir()
                        && section.maybeHas(
                                s -> s.hasLargeCollisionShape() || s.is(Blocks.MOVING_PISTON)))
                    return false;
            }
        }
        return true;
    }
}
