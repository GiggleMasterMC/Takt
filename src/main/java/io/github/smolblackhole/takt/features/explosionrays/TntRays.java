package io.github.smolblackhole.takt.features.explosionrays;

import io.github.smolblackhole.takt.explosion.BlastGeometry;
import io.github.smolblackhole.takt.math.ExplosionRays;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

public final class TntRays {

    private static final float LOSS = ExplosionRays.STEP * 0.75F;

    private TntRays() {}

    public static void consumeStrengths(RandomSource random) {
        for (int i = 0; i < ExplosionRays.COUNT; i++) {
            random.nextFloat();
        }
    }

    public static List<BlockPos> trace(Vec3 center, BlastGeometry space, RandomSource random) {
        var positions = new HashSet<BlockPos>();
        var visited = new long[BlastGeometry.WORDS];
        for (int i = 0; i < ExplosionRays.COUNT; i++) {
            double dx = ExplosionRays.x(i);
            double dy = ExplosionRays.y(i);
            double dz = ExplosionRays.z(i);
            float strength = 4.0F * (0.7F + random.nextFloat() * 0.6F);
            double x = center.x;
            double y = center.y;
            double z = center.z;
            while (strength > 0) {
                int bx = Mth.floor(x);
                int by = Mth.floor(y);
                int bz = Mth.floor(z);
                int cell = BlastGeometry.cell(bx, by, bz);
                if (space.stopsRay(cell)) {
                    break;
                }
                long bit = 1L << cell;
                if ((visited[cell >>> 6] & bit) == 0) {
                    visited[cell >>> 6] |= bit;
                    positions.add(new BlockPos(bx, by, bz));
                }
                x += dx;
                y += dy;
                z += dz;
                strength -= LOSS;
            }
        }
        return new ObjectArrayList<>(positions);
    }
}
