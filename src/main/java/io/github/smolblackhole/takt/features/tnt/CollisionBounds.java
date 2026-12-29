package io.github.smolblackhole.takt.features.tnt;

import net.minecraft.world.phys.AABB;

// Removing a box can only make both shortcuts more conservative
final class CollisionBounds {
    private double minX = Double.POSITIVE_INFINITY;
    private double minY = Double.POSITIVE_INFINITY;
    private double minZ = Double.POSITIVE_INFINITY;
    private double maxX = Double.NEGATIVE_INFINITY;
    private double maxY = Double.NEGATIVE_INFINITY;
    private double maxZ = Double.NEGATIVE_INFINITY;
    private double largestMinX = Double.NEGATIVE_INFINITY;
    private double largestMinY = Double.NEGATIVE_INFINITY;
    private double largestMinZ = Double.NEGATIVE_INFINITY;
    private double smallestMaxX = Double.POSITIVE_INFINITY;
    private double smallestMaxY = Double.POSITIVE_INFINITY;
    private double smallestMaxZ = Double.POSITIVE_INFINITY;

    void include(AABB box) {
        minX = Math.min(minX, box.minX);
        minY = Math.min(minY, box.minY);
        minZ = Math.min(minZ, box.minZ);
        maxX = Math.max(maxX, box.maxX);
        maxY = Math.max(maxY, box.maxY);
        maxZ = Math.max(maxZ, box.maxZ);
        largestMinX = Math.max(largestMinX, box.minX);
        largestMinY = Math.max(largestMinY, box.minY);
        largestMinZ = Math.max(largestMinZ, box.minZ);
        smallestMaxX = Math.min(smallestMaxX, box.maxX);
        smallestMaxY = Math.min(smallestMaxY, box.maxY);
        smallestMaxZ = Math.min(smallestMaxZ, box.maxZ);
    }

    boolean missesAll(AABB box) {
        return !box.intersects(minX, minY, minZ, maxX, maxY, maxZ);
    }

    // Apply vanilla's six strict overlap tests to the most restrictive face on each axis
    boolean coversAll(AABB box) {
        return box.maxX > largestMinX
                && box.minX < smallestMaxX
                && box.maxY > largestMinY
                && box.minY < smallestMaxY
                && box.maxZ > largestMinZ
                && box.minZ < smallestMaxZ;
    }
}
