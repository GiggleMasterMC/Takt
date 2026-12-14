package io.github.smolblackhole.takt.mixins.blockcontacts;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockGetter.class)
interface BlockGetterMixin {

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
}
