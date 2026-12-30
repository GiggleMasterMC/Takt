package io.github.smolblackhole.takt.features.pistonmovement;

import net.minecraft.core.Cursor3D;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** Share the outer cell search, never a shape or a resolved displacement. */
public final class PistonSweep implements AutoCloseable {
    private static final ThreadLocal<PistonSweep> ACTIVE = new ThreadLocal<>();
    private final PistonSweep previous;
    private final ServerLevel level;
    private AABB last;
    private LevelChunkSection lower, upper;
    private int lowerVersion, upperVersion;
    private Bounds bounds;

    public interface Section {
        int takt$blockVersion();
    }

    public record Bounds(int x0, int y0, int z0, int x1, int y1, int z1) {
        public Cursor3D cursor(int left, int bottom, int north, int right, int top, int south) {
            return new Cursor3D(x0, y0, z0, x1, y1, z1) {
                @Override
                public int getNextType() {
                    // Faces and edges refer to the untrimmed box.
                    return (nextX() == left || nextX() == right ? 1 : 0)
                            + (nextY() == bottom || nextY() == top ? 1 : 0)
                            + (nextZ() == north || nextZ() == south ? 1 : 0);
                }
            };
        }
    }

    public PistonSweep(ServerLevel level) {
        this.level = level;
        previous = ACTIVE.get();
        ACTIVE.set(this);
    }

    @Override
    public void close() {
        ACTIVE.set(previous);
    }

    @Nullable
    public static Bounds candidates(
            CollisionGetter world,
            @Nullable Entity entity,
            AABB query,
            int x0,
            int y0,
            int z0,
            int x1,
            int y1,
            int z1) {
        if (entity == null || entity.getClass() != PrimedTnt.class) return null;
        var sweep = ACTIVE.get();
        if (sweep == null || world != sweep.level || entity.level() != sweep.level) return null;
        if (!query.equals(sweep.last)) {
            sweep.last = query;
            sweep.bounds = null;
            return null;
        }
        if (sweep.bounds != null) {
            if (version(sweep.lower) != sweep.lowerVersion
                    || version(sweep.upper) != sweep.upperVersion) {
                sweep.bounds = null;
                sweep.last = null;
                return null;
            }
            return sweep.bounds;
        }
        return sweep.scan(x0, y0, z0, x1, y1, z1);
    }

    private static int version(LevelChunkSection section) {
        return ((Section) section).takt$blockVersion();
    }

    @Nullable
    private Bounds scan(int x0, int y0, int z0, int x1, int y1, int z1) {
        // The entire padded query must fit one chunk column and at most two vertical sections.
        if (x0 >> 4 != x1 >> 4
                || z0 >> 4 != z1 >> 4
                || y1 - y0 > 15
                || level.isOutsideBuildHeight(y0)
                || level.isOutsideBuildHeight(y1)) return null;
        var chunk = level.getChunkSource().getChunkNow(x0 >> 4, z0 >> 4);
        if (chunk == null) return null;
        lower = chunk.getSection(chunk.getSectionIndex(y0));
        upper = chunk.getSection(chunk.getSectionIndex(y1));
        lowerVersion = version(lower);
        upperVersion = version(upper);
        int minX = x0 + 1, minY = y0 + 1, minZ = z0 + 1;
        int maxX = x1 - 1, maxY = y1 - 1, maxZ = z1 - 1;
        for (int y = y0; y <= y1; ++y) {
            var section = y >> 4 == y0 >> 4 ? lower : upper;
            for (int z = z0; z <= z1; ++z) {
                for (int x = x0; x <= x1; ++x) {
                    int edges =
                            (x == x0 || x == x1 ? 1 : 0)
                                    + (y == y0 || y == y1 ? 1 : 0)
                                    + (z == z0 || z == z1 ? 1 : 0);
                    if (edges == 0 || edges == 3) continue;
                    var state = section.getBlockState(x & 15, y & 15, z & 15);
                    if (edges == 1
                            ? !state.hasLargeCollisionShape()
                            : !state.is(Blocks.MOVING_PISTON)) continue;
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    minZ = Math.min(minZ, z);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                    maxZ = Math.max(maxZ, z);
                }
            }
        }
        bounds = new Bounds(minX, minY, minZ, maxX, maxY, maxZ);
        return bounds;
    }
}
