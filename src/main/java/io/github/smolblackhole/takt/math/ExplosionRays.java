package io.github.smolblackhole.takt.math;

public final class ExplosionRays {
    public static final int COUNT = 16 * 16 * 16 - 14 * 14 * 14;
    public static final float STEP = 0.3F;
    public static final int BATCH_SIZE = 8;
    public static final int BATCH_COUNT = COUNT / BATCH_SIZE;
    public static final int COORDINATES = 3 * BATCH_SIZE;
    private static final double[] STEPS = buildSteps();

    private ExplosionRays() {}

    public static double stepX(int ray) {
        return STEPS[index(ray)];
    }

    public static double stepY(int ray) {
        return STEPS[index(ray) + BATCH_SIZE];
    }

    public static double stepZ(int ray) {
        return STEPS[index(ray) + 2 * BATCH_SIZE];
    }

    private static int index(int ray) {
        return ray / BATCH_SIZE * COORDINATES + ray % BATCH_SIZE;
    }

    // Both arrays hold eight X values, then eight Y and eight Z values per batch
    public static void advance(int batch, double[] coordinates) {
        int base = batch * COORDINATES;
        for (int i = 0; i < COORDINATES; i++) {
            coordinates[i] += STEPS[base + i];
        }
    }

    // Float rounding and the order of the boundary cells match Minecraft's strength draws
    private static double[] buildSteps() {
        var steps = new double[BATCH_COUNT * COORDINATES];
        int ray = 0;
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
                    int i = index(ray);
                    steps[i] = dx / length * STEP;
                    steps[i + BATCH_SIZE] = dy / length * STEP;
                    steps[i + 2 * BATCH_SIZE] = dz / length * STEP;
                    ray++;
                }
            }
        }
        return steps;
    }
}
