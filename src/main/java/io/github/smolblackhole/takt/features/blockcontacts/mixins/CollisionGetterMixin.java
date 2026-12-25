package io.github.smolblackhole.takt.features.blockcontacts.mixins;

import io.github.smolblackhole.takt.features.blockcontacts.RestingItemBlocks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CollisionGetter.class)
interface CollisionGetterMixin {
    @Inject(
            method =
                    "noBlockCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Z)Z",
            at = @At("HEAD"),
            cancellable = true)
    private void takt$skipClearBlockSweep(
            Entity entity, AABB box, boolean liquids, CallbackInfoReturnable<Boolean> result) {
        if (!liquids
                && entity instanceof ItemEntity item
                && item.level() == (Object) this
                && RestingItemBlocks.isClear(item, box)) {
            result.setReturnValue(true);
        }
    }
}
