package io.github.smolblackhole.takt.features.tnt.mixins;

import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.TntStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Optimization("stacks")
@Mixin(Entity.class)
abstract class StackMovementMixin {
    @Redirect(
            method = "push(DDD)V",
            order = 11000,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/phys/Vec3;add(DDD)Lnet/minecraft/world/phys/Vec3;"),
            require = 0,
            allow = 1)
    private Vec3 takt$shareVelocity(Vec3 current, double x, double y, double z) {
        if (((Object) this).getClass() != PrimedTnt.class || current.getClass() != Vec3.class)
            return current.add(x, y, z);
        return ((TntStack.Member) this).takt$addVelocity(current, x, y, z);
    }

    @Inject(method = "setBoundingBox", at = @At("HEAD"))
    private void takt$detachMovingCharge(AABB box, CallbackInfo ci) {
        if ((Object) this instanceof PrimedTnt charge) {
            ((TntStack.Member) charge).takt$moveCharge();
        }
    }
}
