package io.github.smolblackhole.takt.math;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ShortBlockSweep {
    public static final int USE_SWEEP = -1;

    private ShortBlockSweep() {}

    /** Returns {@code USE_SWEEP} when ineligible, 0 when the visitor stops, or 1 when complete */
    public static int visitIfEligible(
            AABB box,
            double dx,
            double dy,
            double dz,
            Vec3 movement,
            BlockGetter.BlockStepVisitor visitor) {
        if (!VoxelCrossing.canSkipIntermediateCells(box, movement)) {
            return USE_SWEEP;
        }
        return visitEndpoints(box, dx, dy, dz, movement, visitor) ? 1 : 0;
    }

    private static boolean visitEndpoints(
            AABB box,
            double dx,
            double dy,
            double dz,
            Vec3 movement,
            BlockGetter.BlockStepVisitor visitor) {
        int startMinX = Mth.floor(box.minX + dx);
        int startMinY = Mth.floor(box.minY + dy);
        int startMinZ = Mth.floor(box.minZ + dz);
        int startMaxX = Mth.floor(box.maxX + dx);
        int startMaxY = Mth.floor(box.maxY + dy);
        int startMaxZ = Mth.floor(box.maxZ + dz);
        int endMinX = Mth.floor(box.minX);
        int endMinY = Mth.floor(box.minY);
        int endMinZ = Mth.floor(box.minZ);
        int endMaxX = Mth.floor(box.maxX);
        int endMaxY = Mth.floor(box.maxY);
        int endMaxZ = Mth.floor(box.maxZ);
        boolean xSecond = Direction.axisStepOrder(movement).get(1) == Direction.Axis.X;
        int signX = movement.x < 0 ? -1 : 1;
        int signY = movement.y < 0 ? -1 : 1;
        int signZ = movement.z < 0 ? -1 : 1;
        // The start bounds describe the visited cells once there are no intermediate hits
        for (int step = 0; step < 2; step++) {
            int minX = step == 0 ? startMinX : endMinX;
            int minY = step == 0 ? startMinY : endMinY;
            int minZ = step == 0 ? startMinZ : endMinZ;
            int maxX = step == 0 ? startMaxX : endMaxX;
            int maxY = step == 0 ? startMaxY : endMaxY;
            int maxZ = step == 0 ? startMaxZ : endMaxZ;
            if (step == 1
                    && startMinX <= minX
                    && startMaxX >= maxX
                    && startMinY <= minY
                    && startMaxY >= maxY
                    && startMinZ <= minZ
                    && startMaxZ >= maxZ) {
                return true;
            }
            int firstX = signX < 0 ? maxX : minX;
            int firstY = signY < 0 ? maxY : minY;
            int firstZ = signZ < 0 ? maxZ : minZ;
            int secondSize = xSecond ? maxX - minX : maxZ - minZ;
            int thirdSize = xSecond ? maxZ - minZ : maxX - minX;
            var cursor = new BlockPos.MutableBlockPos();
            for (int iy = 0; iy <= maxY - minY; iy++) {
                int y = firstY + signY * iy;
                for (int second = 0; second <= secondSize; second++) {
                    for (int third = 0; third <= thirdSize; third++) {
                        int x = firstX + signX * (xSecond ? second : third);
                        int z = firstZ + signZ * (xSecond ? third : second);
                        if ((step == 0
                                        || x < startMinX
                                        || x > startMaxX
                                        || y < startMinY
                                        || y > startMaxY
                                        || z < startMinZ
                                        || z > startMaxZ)
                                && !visitor.visit(cursor.set(x, y, z), step)) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }
}
