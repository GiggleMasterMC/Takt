package io.github.smolblackhole.takt.features.blockcontacts;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

public final class RestingItemBlocks {
    private static final double EPSILON = 1.0E-7;

    private RestingItemBlocks() {}

    public static boolean isClear(ItemEntity item, AABB box) {
        var section = airSection(item, box);
        return section != null
                && !section.maybeHas(
                        state -> state.hasLargeCollisionShape() || state.is(Blocks.MOVING_PISTON));
    }

    @Nullable
    public static LevelChunkSection airSection(ItemEntity item, AABB box) {
        if (!item.onGround() || item.noPhysics) {
            return null;
        }
        var pos = item.blockPosition();
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        if (!insideSection(box.minX, box.maxX, x)
                || !insideSection(box.minY, box.maxY, y)
                || !insideSection(box.minZ, box.maxZ, z)) {
            return null;
        }
        if (!(item.level() instanceof ServerLevel level) || level.isOutsideBuildHeight(y)) {
            return null;
        }
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) {
            return null;
        }
        var section = chunk.getSection(chunk.getSectionIndex(y));
        // A single air cell is clear unless an adjacent shape can extend into it.
        return section.getBlockState(x & 15, y & 15, z & 15).isAir() ? section : null;
    }

    private static boolean insideSection(double min, double max, int coordinate) {
        int local = coordinate & 15;
        return local > 0
                && local < 15
                && Mth.floor(min - EPSILON) == coordinate
                && Mth.floor(max + EPSILON) == coordinate;
    }
}
