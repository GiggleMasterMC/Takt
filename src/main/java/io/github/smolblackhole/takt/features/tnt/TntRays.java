package io.github.smolblackhole.takt.features.tnt;

import static io.github.smolblackhole.takt.math.ExplosionRays.BATCH_SIZE;

import io.github.smolblackhole.takt.math.ExplosionRays;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;

public final class TntRays {

    private static final float LOSS = ExplosionRays.STEP * 0.75F;
    // At power four, 5.2 strength permits at most 23 more samples after the origin
    private static final int MAX_STEPS = 23;

    private final BlockPos origin;
    private final Set<BlockPos> positions;
    private final long[] visited = new long[BlastGeometry.WORDS];
    private final double[] coordinates = new double[ExplosionRays.COORDINATES];
    private final float[] strength = new float[BATCH_SIZE];
    private final int[] ends = new int[BATCH_SIZE];
    private final short[] cells = new short[BATCH_SIZE * MAX_STEPS];

    private TntRays(Set<BlockPos> positions, BlockPos origin, int start) {
        this.positions = positions;
        this.origin = origin;
        positions.add(origin);
        visited[start >>> 6] = 1L << start;
    }

    public static void consumeStrengths(RandomSource random) {
        for (int i = 0; i < ExplosionRays.COUNT; i++) {
            random.nextFloat();
        }
    }

    public static List<BlockPos> trace(Vec3 center, BlastGeometry space, RandomSource random) {
        var positions = new HashSet<BlockPos>();
        trace(center, space, random, positions);
        return new ObjectArrayList<>(positions);
    }

    public static void trace(
            Vec3 center, BlastGeometry space, RandomSource random, Set<BlockPos> positions) {
        // All rays start in the same cell, even at an exact block boundary
        var origin = BlockPos.containing(center);
        int start = BlastGeometry.cell(origin.getX(), origin.getY(), origin.getZ());
        if (space.stopsRay(start)) {
            consumeStrengths(random);
            return;
        }
        var rays = new TntRays(positions, origin, start);
        for (int batch = 0; batch < ExplosionRays.BATCH_COUNT; batch++) {
            rays.traceBatch(batch, center, space, random);
            rays.addFirstVisits();
        }
    }

    // Terrain callbacks can consume random numbers or change later blocks. Finish one ray at a time
    public static void traceTerrain(
            ServerExplosion blast, ExplosionDamageCalculator calculator, Set<BlockPos> positions) {
        var level = blast.level();
        var center = blast.center();
        for (int ray = 0; ray < ExplosionRays.COUNT; ray++) {
            double dx = ExplosionRays.stepX(ray);
            double dy = ExplosionRays.stepY(ray);
            double dz = ExplosionRays.stepZ(ray);
            float power = blast.radius() * (0.7F + level.getRandom().nextFloat() * 0.6F);
            double x = center.x;
            double y = center.y;
            double z = center.z;
            while (power > 0) {
                var pos = BlockPos.containing(x, y, z);
                var state = level.getBlockState(pos);
                var fluid = level.getFluidState(pos);
                if (!level.isInWorldBounds(pos)) break;
                var resistance =
                        calculator.getBlockExplosionResistance(blast, level, pos, state, fluid);
                if (resistance.isPresent()) {
                    power -= (resistance.get() + ExplosionRays.STEP) * ExplosionRays.STEP;
                }
                if (power > 0 && calculator.shouldBlockExplode(blast, level, pos, state, power)) {
                    positions.add(pos);
                }
                x += dx;
                y += dy;
                z += dz;
                power -= LOSS;
            }
        }
    }

    private void traceBatch(int batch, Vec3 center, BlastGeometry space, RandomSource random) {
        Arrays.fill(coordinates, 0, BATCH_SIZE, center.x);
        Arrays.fill(coordinates, BATCH_SIZE, 2 * BATCH_SIZE, center.y);
        Arrays.fill(coordinates, 2 * BATCH_SIZE, coordinates.length, center.z);
        for (int lane = 0; lane < BATCH_SIZE; lane++) {
            strength[lane] = 4.0F * (0.7F + random.nextFloat() * 0.6F) - LOSS;
            ends[lane] = lane * MAX_STEPS;
        }
        int active = (1 << BATCH_SIZE) - 1;
        while (active != 0) {
            ExplosionRays.advance(batch, coordinates);
            for (int remaining = active; remaining != 0; remaining &= remaining - 1) {
                int lane = Integer.numberOfTrailingZeros(remaining);
                int cell =
                        BlastGeometry.cell(
                                Mth.floor(coordinates[lane]),
                                Mth.floor(coordinates[lane + BATCH_SIZE]),
                                Mth.floor(coordinates[lane + 2 * BATCH_SIZE]));
                if (space.stopsRay(cell)) {
                    active &= ~(1 << lane);
                    continue;
                }
                if ((visited[cell >>> 6] & (1L << cell)) == 0) {
                    cells[ends[lane]++] = (short) cell;
                }
                strength[lane] -= LOSS;
                if (strength[lane] <= 0) {
                    active &= ~(1 << lane);
                }
            }
        }
    }

    // Two lanes can reach the same cell. The earlier ray wins even if it takes more steps
    private void addFirstVisits() {
        for (int lane = 0; lane < BATCH_SIZE; lane++) {
            for (int i = lane * MAX_STEPS; i < ends[lane]; i++) {
                int cell = cells[i];
                long bit = 1L << cell;
                if ((visited[cell >>> 6] & bit) == 0) {
                    visited[cell >>> 6] |= bit;
                    positions.add(BlastGeometry.position(origin, cell));
                }
            }
        }
    }
}
