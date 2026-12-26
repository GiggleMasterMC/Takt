package io.github.smolblackhole.takt.math;

public final class ExplosionRays {
    public static final int COUNT = 16 * 16 * 16 - 14 * 14 * 14;
    public static final float STEP = 0.3F;
    private static final int AXES = 3;
    private static final double[] STEPS = buildSteps();

    private ExplosionRays() {}

    public static double x(int ray) {
        return STEPS[ray * AXES];
    }

    public static double y(int ray) {
        return STEPS[ray * AXES + 1];
    }

    public static double z(int ray) {
        return STEPS[ray * AXES + 2];
    }

    // Float rounding and the order of the boundary cells match Minecraft's strength draws
    private static double[] buildSteps() {
        var steps = new double[COUNT * AXES];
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
