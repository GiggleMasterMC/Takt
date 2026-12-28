package io.github.smolblackhole.takt.features.explosionstacks.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.smolblackhole.takt.features.explosionstacks.TntBlastBox;
import io.github.smolblackhole.takt.features.explosionstacks.TntStack;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.util.Continuation;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntitySection.class)
abstract class EntitySectionMixin {
    @Shadow @Final private ClassInstanceMultiMap<EntityAccess> storage;
    @Unique private TntStack takt$stack;

    @ModifyExpressionValue(
            method = "remove",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/util/ClassInstanceMultiMap;remove(Ljava/lang/Object;)Z"))
    private boolean takt$forgetTarget(boolean removed, EntityAccess entity) {
        if (removed && takt$stack != null && !takt$stack.remove(entity)) {
            takt$stack = null;
        }
        return removed;
    }

    @Inject(
            cancellable = true,
            method =
                    "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/Continuation;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/util/ClassInstanceMultiMap;iterator()Ljava/util/Iterator;"))
    private void takt$visitBlastTargets(
            AABB box,
            AbortableIterationConsumer<EntityAccess> consumer,
            CallbackInfoReturnable<Continuation> result) {
        if (!(box instanceof TntBlastBox) || storage.size() < TntStack.MIN_SIZE) {
            return;
        }
        if (takt$stack == null) {
            takt$stack = new TntStack(storage);
        }
        var outcome = takt$stack.visit(box, storage, consumer);
        if (outcome != null) {
            result.setReturnValue(outcome);
        }
    }
}
