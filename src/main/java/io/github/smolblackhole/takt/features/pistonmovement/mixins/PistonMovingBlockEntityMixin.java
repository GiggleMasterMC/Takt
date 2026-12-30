package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.features.pistonmovement.PistonSweep;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PistonMovingBlockEntity.class)
abstract class PistonMovingBlockEntityMixin {
    @Unique private static final AABB TAKT_UNIT_BOX = new AABB(BlockPos.ZERO);

    @WrapMethod(method = "moveCollidedEntities")
    private static void takt$shareSweep(
            Level level,
            BlockPos pos,
            float progress,
            PistonMovingBlockEntity piston,
            Operation<Void> original) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()) {
            original.call(level, pos, progress, piston);
            return;
        }
        try (var ignored = new PistonSweep(server)) {
            original.call(level, pos, progress, piston);
        }
    }

    @WrapOperation(
            method = "fixEntityWithinPistonBase",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/phys/shapes/VoxelShape;bounds()Lnet/minecraft/world/phys/AABB;"),
            require = 1,
            allow = 1)
    private static AABB takt$baseBounds(VoxelShape shape, Operation<AABB> original) {
        return shape == Shapes.block() ? TAKT_UNIT_BOX : original.call(shape);
    }
}
