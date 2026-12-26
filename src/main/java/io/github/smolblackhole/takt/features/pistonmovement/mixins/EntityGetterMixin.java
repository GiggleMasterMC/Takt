package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.pistonmovement.TntCollisionBox;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityGetter.class)
interface EntityGetterMixin {
    @WrapOperation(
            method = "getEntityCollisions",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/phys/AABB;inflate(D)Lnet/minecraft/world/phys/AABB;"),
            require = 0,
            allow = 1)
    private AABB takt$inflateCollisionBox(
            AABB box,
            double margin,
            Operation<AABB> original,
            @Local(argsOnly = true) Entity source) {
        if (source != null
                && source.getClass() == PrimedTnt.class
                && box.getClass() == AABB.class) {
            return new TntCollisionBox(box, margin);
        }
        return original.call(box, margin);
    }
}
