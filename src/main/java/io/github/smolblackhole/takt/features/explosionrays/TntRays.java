package io.github.smolblackhole.takt.features.explosionrays;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

public final class TntRays {

    private static final int COUNT = 16 * 16 * 16 - 14 * 14 * 14;
    private static final float STEP = 0.3F;
    private static final float LOSS = STEP * 0.75F;

    private TntRays() {}

    public static void consumeStrengths(RandomSource random) {
        for (int i = 0; i < COUNT; i++) {
            random.nextFloat();
        }
    }

    public static List<BlockPos> trace(Vec3 center, BlastSpace space, RandomSource random) {
        var positions = new HashSet<BlockPos>();
        var visited = new long[BlastSpace.WORDS];
        var steps = Directions.STEPS;
        for (int i = 0; i < steps.length; i += 3) {
            float strength = 4.0F * (0.7F + random.nextFloat() * 0.6F);
            double x = center.x;
            double y = center.y;
            double z = center.z;
            while (strength > 0) {
                int bx = Mth.floor(x);
                int by = Mth.floor(y);
                int bz = Mth.floor(z);
                int cell = BlastSpace.cell(bx, by, bz);
                if (space.stopsRay(cell)) {
                    break;
                }
                long bit = 1L << cell;
                if ((visited[cell >>> 6] & bit) == 0) {
                    visited[cell >>> 6] |= bit;
                    positions.add(new BlockPos(bx, by, bz));
                }
                x += steps[i];
                y += steps[i + 1];
                z += steps[i + 2];
                strength -= LOSS;
            }
        }
        return new ObjectArrayList<>(positions);
    }

    // Lithium only needs the random draws and never initializes this table
    private static final class Directions {

        static final double[] STEPS = build();

        private static double[] build() {
            var steps = new double[COUNT * 3];
            int i = 0;
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        if (x != 0 && x != 15 && y != 0 && y != 15 && z != 0 && z != 15) {
                            continue;
                        }
                        double dx = x / 15.0F * 2.0F - 1.0F;
                        double dy = y / 15.0F * 2.0F - 1.0F;
                        double dz = z / 15.0F * 2.0F - 1.0F;
                        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        steps[i++] = dx / length * STEP;
                        steps[i++] = dy / length * STEP;
                        steps[i++] = dz / length * STEP;
                    }
                }
            }
            return steps;
        }
    }
}
