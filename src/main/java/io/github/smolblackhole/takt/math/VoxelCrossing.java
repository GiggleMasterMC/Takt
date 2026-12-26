package io.github.smolblackhole.takt.math;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class VoxelCrossing {
    // Keep a margin around the one-block crossing for Vanilla's reciprocal and multiplication
    // rounding
    private static final double FACE_DISTANCE_MARGIN = 1e-12;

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
        if (height >= 1 || Math.abs(movement.y) >= 1) {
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
                    || (Math.abs(movement.x) < 1 && startsInsideOneCell(destination, movement));
        }
        if (movement.x == 0 && movement.z == 0) {
            return clearAxis(destination.minY, destination.maxY, -height, movement.y)
                    || startsInsideOneCell(destination, movement);
        }
        if (movement.x == 0 && movement.y == 0) {
            return clearAxis(destination.minZ, destination.maxZ, depth, movement.z)
                    || (Math.abs(movement.z) < 1 && startsInsideOneCell(destination, movement));
        }
        if (height >= 0.5) {
            return false;
        }
        return clearDiagonal(destination, movement, width, height, depth);
    }

    // A sub-block push along one axis can add only the adjacent cell, always at step 1
    private static boolean startsInsideOneCell(AABB box, Vec3 movement) {
        return insideCell(box.minX - movement.x, box.maxX - movement.x)
                && insideCell(box.minY - movement.y, box.maxY - movement.y)
                && insideCell(box.minZ - movement.z, box.maxZ - movement.z);
    }

    private static boolean insideCell(double min, double max) {
        // Allow for corner rounding at the world border and Vanilla's inward clip adjustment
        int cell = Mth.floor(min);
        return min > cell + 1e-7 && max < cell + 1.0 - 1e-7 && max - min < 1.0 - 2 * Mth.EPSILON;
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
