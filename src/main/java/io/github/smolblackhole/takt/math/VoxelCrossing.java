package io.github.smolblackhole.takt.math;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class VoxelCrossing {
    // Keep a margin around the one-block crossing for Vanilla's reciprocal and multiplication
    // rounding
    private static final double FACE_DISTANCE_MARGIN = 1e-12;
    private static final double CORNER_MARGIN = 1e-7;
    private static final double MAX_HORIZONTAL_SWEEP_HEIGHT = 2.0;

    private VoxelCrossing() {}

    public static double normalizeInitialTime(double time, Vec3 corner) {
        // A finite corner can produce NaN here only when an infinite reciprocal meets a zero gap
        if (Double.isNaN(time)
                && Double.isFinite(corner.x)
                && Double.isFinite(corner.y)
                && Double.isFinite(corner.z)) {
            return 0.0;
        }
        return time;
    }

    public static boolean canSkipIntermediateCells(AABB destination, Vec3 movement) {
        double height = destination.getYsize();
        if (height > MAX_HORIZONTAL_SWEEP_HEIGHT || Math.abs(movement.y) >= 1) {
            return false;
        }
        double width = destination.getXsize();
        double depth = destination.getZsize();
        if (width >= 1 || depth >= 1) {
            return false;
        }

        // For a single moving axis Vanilla breaks the two zero-axis ties at +X, -Y or +Z
        if (movement.y == 0 && movement.z == 0) {
            return clearAxis(destination.minX, destination.maxX, width, movement.x)
                    || (startsInOneCell(destination.minX, destination.maxX, movement.x)
                            && stableSpan(destination.minY, destination.maxY)
                            && stableSpan(destination.minZ, destination.maxZ));
        }
        if (movement.x == 0 && movement.z == 0) {
            if (height >= 1) {
                return false;
            }
            return clearAxis(destination.minY, destination.maxY, -height, movement.y)
                    || (insideCell(destination.minX, destination.maxX)
                            && insideCell(
                                    destination.minY - movement.y, destination.maxY - movement.y)
                            && insideCell(destination.minZ, destination.maxZ));
        }
        if (movement.x == 0 && movement.y == 0) {
            return clearAxis(destination.minZ, destination.maxZ, depth, movement.z)
                    || (startsInOneCell(destination.minZ, destination.maxZ, movement.z)
                            && stableSpan(destination.minY, destination.maxY)
                            && stableSpan(destination.minX, destination.maxX));
        }
        if (height >= 0.5) {
            return false;
        }
        return clearDiagonal(destination, movement, width, height, depth);
    }

    // A sub-block push from one cell can only add the adjacent column at step 1
    private static boolean startsInOneCell(double min, double max, double delta) {
        return Math.abs(delta) < 1 && insideCell(min - delta, max - delta);
    }

    // Vanilla clamps the swept corner inward, then reconstructs the opposite face.
    // Keep both faces clear of rounding and reject spans that nearly fill or barely
    // touch the outer cells, where clamping can change the set of contacts
    private static boolean stableSpan(double min, double max) {
        double low = Mth.frac(min);
        double high = Mth.frac(max);
        return low > CORNER_MARGIN
                && low < 1 - CORNER_MARGIN
                && high > CORNER_MARGIN
                && high < 1 - CORNER_MARGIN
                && Math.abs(high - low) < 1 - 2 * Mth.EPSILON;
    }

    private static boolean insideCell(double min, double max) {
        // Allow for corner rounding at the world border and Vanilla's inward clip adjustment
        int cell = Mth.floor(min);
        return min > cell + CORNER_MARGIN
                && max < cell + 1.0 - CORNER_MARGIN
                && max - min < 1.0 - 2 * Mth.EPSILON;
    }

    private static boolean clearAxis(double min, double max, double signedSize, double movement) {
        double start = Mth.lerp(0.5, min, max) + signedSize * 0.5 - movement;
        return firstFaceBeyondEnd(start, movement, Math.abs(movement));
    }

    private static boolean clearDiagonal(
            AABB destination, Vec3 movement, double width, double height, double depth) {
        double absX = Math.abs(movement.x);
        double absY = Math.abs(movement.y);
        double absZ = Math.abs(movement.z);
        int signX = movement.x < 0 ? -1 : 1;
        int signY = movement.y < 0 ? -1 : 1;
        int signZ = movement.z < 0 ? -1 : 1;
        int cornerX;
        int cornerY;
        int cornerZ;
        // Match Vanilla's corner permutations and axis ties
        if (absX <= absY && absX <= absZ) {
            cornerX = -signX;
            cornerY = -signZ;
            cornerZ = signY;
        } else if (absY <= absZ) {
            cornerX = signZ;
            cornerY = -signY;
            cornerZ = -signX;
        } else {
            cornerX = -signY;
            cornerY = signX;
            cornerZ = -signZ;
        }

        double startX =
                Mth.lerp(0.5, destination.minX, destination.maxX)
                        + width * 0.5 * cornerX
                        - movement.x;
        double startY =
                Mth.lerp(0.5, destination.minY, destination.maxY)
                        + height * 0.5 * cornerY
                        - movement.y;
        double startZ =
                Mth.lerp(0.5, destination.minZ, destination.maxZ)
                        + depth * 0.5 * cornerZ
                        - movement.z;
        return firstFaceBeyondEnd(startX, movement.x, absX)
                && firstFaceBeyondEnd(startY, movement.y, absY)
                && firstFaceBeyondEnd(startZ, movement.z, absZ);
    }

    private static boolean firstFaceBeyondEnd(double start, double movement, double magnitude) {
        if (movement == 0) {
            // A stationary axis may visit the starting cell again, but its clip cannot enter a new
            // face
            return true;
        }
        double fraction = Mth.frac(start);
        double distance = movement > 0 ? 1 - fraction : fraction;
        return distance > magnitude + FACE_DISTANCE_MARGIN;
    }
}
