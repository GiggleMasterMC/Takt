package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.features.pistonmovement.PistonSweep;
import net.minecraft.core.Cursor3D;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockCollisions.class)
abstract class BlockCollisionsMixin {
    @Shadow @Final private CollisionContext context;
    @Shadow @Final private AABB box;
    @Shadow @Final private CollisionGetter collisionGetter;

    @WrapOperation(
            method =
                    "<init>(Lnet/minecraft/world/level/CollisionGetter;Lnet/minecraft/world/phys/shapes/CollisionContext;Lnet/minecraft/world/phys/AABB;ZLjava/util/function/BiFunction;)V",
            at = @At(value = "NEW", target = "(IIIIII)Lnet/minecraft/core/Cursor3D;"),
            require = 1,
            allow = 1)
    private Cursor3D takt$trimSweep(
            int x0, int y0, int z0, int x1, int y1, int z1, Operation<Cursor3D> original) {
        if (context instanceof EntityCollisionContext entity) {
            var bounds =
                    PistonSweep.candidates(
                            collisionGetter, entity.getEntity(), box, x0, y0, z0, x1, y1, z1);
            if (bounds != null) return bounds.cursor(x0, y0, z0, x1, y1, z1);
        }
        return original.call(x0, y0, z0, x1, y1, z1);
    }
}
