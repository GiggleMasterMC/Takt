package io.github.smolblackhole.takt.features.explosionstacks.mixins;

import io.github.smolblackhole.takt.features.explosionstacks.TntStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class EntityMixin {
    @Inject(method = "setBoundingBox", at = @At("HEAD"))
    private void takt$detachMovingCharge(AABB box, CallbackInfo ci) {
        if ((Object) this instanceof PrimedTnt charge) {
            ((TntStack.Member) charge).takt$leaveStack();
        }
    }
}
