package io.github.smolblackhole.takt.features.explosiontargets.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.explosiontargets.ExplosionQuery;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntitySection.class)
abstract class EntitySectionMixin {
    @ModifyExpressionValue(
            method =
                    "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/Continuation;",
            at =
                    @At(
                            value = "FIELD",
                            target =
                                    "Lnet/minecraft/world/level/entity/EntitySection;storage:Lnet/minecraft/util/ClassInstanceMultiMap;"))
    private ClassInstanceMultiMap<? extends EntityAccess> takt$reserveTargets(
            ClassInstanceMultiMap<? extends EntityAccess> storage,
            @Local(argsOnly = true) AABB box) {
        if (box instanceof ExplosionQuery query) {
            query.reserveTargets(storage);
        }
        return storage;
    }
}
