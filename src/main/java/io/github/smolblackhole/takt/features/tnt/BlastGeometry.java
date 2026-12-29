package io.github.smolblackhole.takt.features.tnt;

import io.github.smolblackhole.takt.features.tnt.mixins.ExplosionSourceAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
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

    static BlockPos position(BlockPos origin, int cell) {
        return origin.offset(
                displacement(origin.getX(), cell),
                displacement(origin.getY(), cell >>> 8),
                displacement(origin.getZ(), cell >>> 4));
    }

    // The signed four-bit delta is unique within REACH, including negative section edges
    private static int displacement(int origin, int coordinate) {
        return ((coordinate - origin + 8) & 15) - 8;
    }

    public boolean stopsRay(int cell) {
        return shields != null && (shields[cell >>> 6] & (1L << cell)) != 0;
    }

    public static boolean isLoaded(ServerExplosion blast) {
        var level = blast.level();
        var origin = BlockPos.containing(blast.center());
        var min = origin.offset(-REACH, -REACH, -REACH);
        var max = origin.offset(REACH, REACH, REACH);
        if (!level.isInWorldBounds(min) || !level.isInWorldBounds(max)) return false;
        var chunks = level.getChunkSource();
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (chunks.getChunkNow(x, z) == null) return false;
            }
        }
        return true;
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
        if (explosion.radius() != 4.0F
                || !ExplosionSource.isEntityBasedTnt(source, calculator)
                || !(calculator instanceof ExplosionSourceAccessor access)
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
        return inspect(
                level,
                min.getX(),
                min.getY(),
                min.getZ(),
                max.getX(),
                max.getY(),
                max.getZ(),
                mode);
    }

    // Entity callbacks can edit blocks after the block rays. Read live sections for each target
    public static boolean isAir(
            ServerLevel level, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (minX < -Level.MAX_LEVEL_SIZE
                || minZ < -Level.MAX_LEVEL_SIZE
                || maxX >= Level.MAX_LEVEL_SIZE
                || maxZ >= Level.MAX_LEVEL_SIZE
                || level.isOutsideBuildHeight(minY)
                || level.isOutsideBuildHeight(maxY)) {
            return false;
        }

        // Only the low four bits can differ within one section
        int changed = (minX ^ maxX) | (minY ^ maxY) | (minZ ^ maxZ);
        if ((changed & ~SectionPos.SECTION_MASK) != 0) {
            return inspect(level, minX, minY, minZ, maxX, maxY, maxZ, Inspection.AIR_ONLY) == CLEAR;
        }

        var chunk = level.getChunkSource().getChunkNow(minX >> 4, minZ >> 4);
        if (chunk == null) {
            return false;
        }
        var section = chunk.getSection(chunk.getSectionIndex(minY));
        return section.hasOnlyAir()
                || inspectSection(
                        Inspection.AIR_ONLY,
                        null,
                        section,
                        SectionPos.sectionRelative(minX),
                        SectionPos.sectionRelative(minY),
                        SectionPos.sectionRelative(minZ),
                        SectionPos.sectionRelative(maxX),
                        SectionPos.sectionRelative(maxY),
                        SectionPos.sectionRelative(maxZ));
    }

    @Nullable
    private static BlastGeometry inspect(
            ServerLevel level,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ,
            Inspection mode) {
        long[] shields = null;
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                var chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    return null;
                }
                for (int cy = minY >> 4; cy <= maxY >> 4; cy++) {
                    var section = chunk.getSection(chunk.getSectionIndex(cy << 4));
                    if (section.hasOnlyAir()) {
                        continue;
                    }
                    // A palette can include stale entries and blocks outside the blast
                    if (mode == Inspection.CHECK_SHIELDS
                            && !section.maybeHas(state -> !state.isAir() && !isShield(state))) {
                        continue;
                    }
                    if (mode == Inspection.TRACE_RAYS && shields == null) {
                        shields = new long[WORDS];
                    }
                    if (!inspectSection(
                            mode,
                            shields,
                            section,
                            Math.max(0, minX - (cx << 4)),
                            Math.max(0, minY - (cy << 4)),
                            Math.max(0, minZ - (cz << 4)),
                            Math.min(15, maxX - (cx << 4)),
                            Math.min(15, maxY - (cy << 4)),
                            Math.min(15, maxZ - (cz << 4)))) {
                        return null;
                    }
                }
            }
        }
        return shields == null ? CLEAR : new BlastGeometry(shields);
    }

    private static boolean isShield(BlockState state) {
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
    }

    private static boolean inspectSection(
            Inspection mode,
            @Nullable long[] shields,
            LevelChunkSection section,
            int left,
            int bottom,
            int near,
            int right,
            int top,
            int far) {
        for (int y = bottom; y <= top; y++) {
            for (int z = near; z <= far; z++) {
                for (int x = left; x <= right; x++) {
                    var state = section.getBlockState(x, y, z);
                    if (state.isAir()) {
                        continue;
                    }
                    if (mode == Inspection.AIR_ONLY || !isShield(state)) {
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
