package io.github.smolblackhole.takt.explosion;

import io.github.smolblackhole.takt.features.explosionrays.mixins.EntityBasedExplosionDamageCalculatorAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

public final class BlastGeometry {
    private enum Inspection {
        AIR_ONLY,
        CHECK_SHIELDS,
        TRACE_RAYS
    }

    // At power 4 the strongest ray makes 24 samples, at most 23 * 0.3 blocks from the center
    private static final int REACH = 7;
    public static final int WORDS = 4096 / Long.SIZE;
    private static final BlastGeometry CLEAR = new BlastGeometry(null);

    @Nullable private final long[] shields;

    private BlastGeometry(@Nullable long[] shields) {
        this.shields = shields;
    }

    // Each axis spans at most 15 cells, so its low four bits are unique within this blast
    public static int cell(int x, int y, int z) {
        return (y & 15) << 8 | (z & 15) << 4 | (x & 15);
    }

    public boolean stopsRay(int cell) {
        return shields != null && (shields[cell >>> 6] & (1L << cell)) != 0;
    }

    @Nullable
    public static BlastGeometry find(
            ServerExplosion explosion, ExplosionDamageCalculator calculator) {
        return find(explosion, calculator, Inspection.TRACE_RAYS);
    }

    public static boolean canSkipAirRays(
            ServerExplosion explosion, ExplosionDamageCalculator calculator) {
        return find(explosion, calculator, Inspection.CHECK_SHIELDS) != null;
    }

    @Nullable
    private static BlastGeometry find(
            ServerExplosion explosion, ExplosionDamageCalculator calculator, Inspection mode) {
        var source = explosion.getDirectSourceEntity();
        if (source == null
                || source.getClass() != PrimedTnt.class
                || explosion.radius() != 4.0F
                || calculator.getClass() != EntityBasedExplosionDamageCalculator.class
                || !(calculator instanceof EntityBasedExplosionDamageCalculatorAccessor access)
                || access.takt$source() != source) {
            return null;
        }
        var level = explosion.level();
        var center = BlockPos.containing(explosion.center());
        var min = center.offset(-REACH, -REACH, -REACH);
        var max = center.offset(REACH, REACH, REACH);
        if (!level.isInWorldBounds(min) || !level.isInWorldBounds(max)) {
            return null;
        }
        return inspect(level, min, max, mode);
    }

    // Entity callbacks can edit blocks after the block rays. Read live sections for each target
    public static boolean isAir(ServerLevel level, BlockPos min, BlockPos max) {
        return level.isInWorldBounds(min)
                && level.isInWorldBounds(max)
                && inspect(level, min, max, Inspection.AIR_ONLY) == CLEAR;
    }

    public static boolean emptySection(ServerLevel level, int x, int y, int z) {
        if (level.isOutsideBuildHeight(y)) {
            return false;
        }
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        return chunk != null && chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir();
    }

    @Nullable
    private static BlastGeometry inspect(
            ServerLevel level, BlockPos min, BlockPos max, Inspection mode) {
        long[] shields = null;
        for (int cx = min.getX() >> 4; cx <= max.getX() >> 4; cx++) {
            for (int cz = min.getZ() >> 4; cz <= max.getZ() >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    return null;
                }
                for (int cy = min.getY() >> 4; cy <= max.getY() >> 4; cy++) {
                    var section = chunk.getSection(chunk.getSectionIndex(cy << 4));
                    if (section.hasOnlyAir()) {
                        continue;
                    }
                    if (mode == Inspection.TRACE_RAYS && shields == null) {
                        shields = new long[WORDS];
                    }
                    if (!inspectSection(
                            mode, shields, section, min, max, cx << 4, cy << 4, cz << 4)) {
                        return null;
                    }
                }
            }
        }
        return shields == null ? CLEAR : new BlastGeometry(shields);
    }

    private static boolean inspectSection(
            Inspection mode,
            @Nullable long[] shields,
            LevelChunkSection section,
            BlockPos min,
            BlockPos max,
            int x0,
            int y0,
            int z0) {
        int left = Math.max(0, min.getX() - x0);
        int right = Math.min(15, max.getX() - x0);
        int near = Math.max(0, min.getZ() - z0);
        int far = Math.min(15, max.getZ() - z0);
        int bottom = Math.max(0, min.getY() - y0);
        int top = Math.min(15, max.getY() - y0);
        for (int y = bottom; y <= top; y++) {
            for (int z = near; z <= far; z++) {
                for (int x = left; x <= right; x++) {
                    var state = section.getBlockState(x, y, z);
                    if (state.isAir()) {
                        continue;
                    }
                    if (mode == Inspection.AIR_ONLY
                            || !(state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK))) {
                        return false;
                    }
                    if (shields != null) {
                        int cell = cell(x, y, z);
                        shields[cell >>> 6] |= 1L << cell;
                    }
                }
            }
        }
        return true;
    }
}
