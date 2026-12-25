package io.github.smolblackhole.takt.features.blockcontacts.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.math.ShortBlockSweep;
import io.github.smolblackhole.takt.math.VoxelCrossing;
import it.unimi.dsi.fastutil.Hash;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockGetter.class)
interface BlockGetterMixin {

    @Shadow
    private static int addCollisionsAlongTravel(
            LongSet visited, Vec3 movement, AABB box, BlockGetter.BlockStepVisitor visitor) {
        throw new AssertionError();
    }

    // The first stores initialize the three face times. Later stores advance them inside the sweep
    @ModifyVariable(
            method = "addCollisionsAlongTravel",
            at = @At(value = "STORE", ordinal = 0),
            index = 26,
            require = 1,
            allow = 1)
    private static double takt$firstFaceTimeX(double time, @Local(index = 13) Vec3 origin) {
        return VoxelCrossing.normalizeInitialTime(time, origin);
    }

    @ModifyVariable(
            method = "addCollisionsAlongTravel",
            at = @At(value = "STORE", ordinal = 0),
            index = 28,
            require = 1,
            allow = 1)
    private static double takt$firstFaceTimeY(double time, @Local(index = 13) Vec3 origin) {
        return VoxelCrossing.normalizeInitialTime(time, origin);
    }

    @ModifyVariable(
            method = "addCollisionsAlongTravel",
            at = @At(value = "STORE", ordinal = 0),
            index = 30,
            require = 1,
            allow = 1)
    private static double takt$firstFaceTimeZ(double time, @Local(index = 13) Vec3 origin) {
        return VoxelCrossing.normalizeInitialTime(time, origin);
    }

    @Inject(
            method = "forEachBlockIntersectedBetween",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/BlockPos;"
                                            + "betweenClosed(Lnet/minecraft/world/phys/AABB;)Ljava/lang/Iterable;"),
            cancellable = true)
    private static void takt$visitStationaryBlocks(
            Vec3 from,
            Vec3 to,
            AABB box,
            BlockGetter.BlockStepVisitor visitor,
            CallbackInfoReturnable<Boolean> result) {
        if (!(box.minX >= Integer.MIN_VALUE
                && box.maxX <= Integer.MAX_VALUE
                && box.minY >= Integer.MIN_VALUE
                && box.maxY <= Integer.MAX_VALUE
                && box.minZ >= Integer.MIN_VALUE
                && box.maxZ <= Integer.MAX_VALUE)) {
            return;
        }

        int minX = Mth.floor(box.minX);
        int minY = Mth.floor(box.minY);
        int minZ = Mth.floor(box.minZ);
        int width = Mth.floor(box.maxX) - minX + 1;
        int height = Mth.floor(box.maxY) - minY + 1;
        int depth = Mth.floor(box.maxZ) - minZ + 1;
        // The iterator uses an int volume. Keep oversized boxes on the original path
        if (width <= 0
                || height <= 0
                || depth <= 0
                || width > 1024
                || height > 1024
                || depth > 1024) {
            return;
        }

        var cursor = new BlockPos.MutableBlockPos();
        for (int z = 0; z < depth; z++) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (!visitor.visit(cursor.set(minX + x, minY + y, minZ + z), 0)) {
                        result.setReturnValue(false);
                        return;
                    }
                }
            }
        }
        result.setReturnValue(true);
    }

    @Inject(
            method = "forEachBlockIntersectedBetween",
            at = @At(value = "NEW", target = "it/unimi/dsi/fastutil/longs/LongOpenHashSet"),
            cancellable = true)
    private static void takt$visitMovingBlocks(
            Vec3 from,
            Vec3 to,
            AABB box,
            BlockGetter.BlockStepVisitor visitor,
            CallbackInfoReturnable<Boolean> result,
            @Local(ordinal = 2) Vec3 movement) {
        // The input box is at the destination, so undo the movement for the start box
        double dx = -movement.x;
        double dy = -movement.y;
        double dz = -movement.z;
        // Leave custom boxes and non-finite or out-of-world coordinates to Vanilla
        if (box.getClass() != AABB.class
                || !takt$hasOrdinaryBounds(box, 0, 0, 0)
                || !takt$hasOrdinaryBounds(box, dx, dy, dz)) {
            return;
        }

        int direct = ShortBlockSweep.visitIfEligible(box, dx, dy, dz, movement, visitor);
        if (direct != ShortBlockSweep.USE_SWEEP) {
            result.setReturnValue(direct == 1);
            return;
        }

        // Walk both endpoint boxes directly and leave the intervening sweep to Vanilla
        var visited =
                new LongOpenHashSet(
                        takt$fitsTwoContactCells(box, dx, dy, dz) ? 2 : Hash.DEFAULT_INITIAL_SIZE);
        // Y stays outermost and Vanilla orders X and Z, including ties
        boolean xSecond = Direction.axisStepOrder(movement).get(1) == Direction.Axis.X;
        if (!takt$visitEndpoint(box, dx, dy, dz, movement, xSecond, visited, 0, visitor)) {
            result.setReturnValue(false);
            return;
        }
        int lastStep = addCollisionsAlongTravel(visited, movement, box, visitor);
        result.setReturnValue(
                lastStep >= 0
                        && takt$visitEndpoint(
                                box, 0, 0, 0, movement, xSecond, visited, lastStep + 1, visitor));
    }

    @Unique
    private static boolean takt$fitsTwoContactCells(AABB box, double dx, double dy, double dz) {
        // A short box can still cross a single face when the sweep cannot be skipped
        // Keep the default capacity for taller boxes and sweeps that span several faces
        return box.getYsize() < 0.5
                && takt$additionalCells(box.minX, box.maxX, dx)
                                + takt$additionalCells(box.minY, box.maxY, dy)
                                + takt$additionalCells(box.minZ, box.maxZ, dz)
                        <= 1;
    }

    @Unique
    private static int takt$additionalCells(double min, double max, double offset) {
        return Mth.floor(max + Math.max(offset, 0)) - Mth.floor(min + Math.min(offset, 0));
    }

    @Unique
    private static boolean takt$hasOrdinaryBounds(AABB box, double dx, double dy, double dz) {
        double limit = Level.MAX_LEVEL_SIZE;
        return box.minX + dx >= -limit
                && box.maxX + dx <= limit
                && box.minY + dy >= -limit
                && box.maxY + dy <= limit
                && box.minZ + dz >= -limit
                && box.maxZ + dz <= limit;
    }

    @Unique
    private static boolean takt$visitEndpoint(
            AABB box,
            double dx,
            double dy,
            double dz,
            Vec3 movement,
            boolean xSecond,
            LongSet visited,
            int step,
            BlockGetter.BlockStepVisitor visitor) {
        int minX = Mth.floor(box.minX + dx);
        int minY = Mth.floor(box.minY + dy);
        int minZ = Mth.floor(box.minZ + dz);
        int maxX = Mth.floor(box.maxX + dx);
        int maxY = Mth.floor(box.maxY + dy);
        int maxZ = Mth.floor(box.maxZ + dz);
        int startX = movement.x < 0 ? maxX : minX;
        int startY = movement.y < 0 ? maxY : minY;
        int startZ = movement.z < 0 ? maxZ : minZ;
        int signX = movement.x < 0 ? -1 : 1;
        int signY = movement.y < 0 ? -1 : 1;
        int signZ = movement.z < 0 ? -1 : 1;
        int secondSize = xSecond ? maxX - minX : maxZ - minZ;
        int thirdSize = xSecond ? maxZ - minZ : maxX - minX;

        var cursor = new BlockPos.MutableBlockPos();
        for (int iy = 0; iy <= maxY - minY; iy++) {
            int y = startY + signY * iy;
            for (int second = 0; second <= secondSize; second++) {
                for (int third = 0; third <= thirdSize; third++) {
                    int x = startX + signX * (xSecond ? second : third);
                    int z = startZ + signZ * (xSecond ? third : second);
                    cursor.set(x, y, z);
                    // Visit each start block before recording it and skip old blocks at the end
                    if (step == 0) {
                        if (!visitor.visit(cursor, step)) {
                            return false;
                        }
                        visited.add(cursor.asLong());
                    } else if (visited.add(cursor.asLong()) && !visitor.visit(cursor, step)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
