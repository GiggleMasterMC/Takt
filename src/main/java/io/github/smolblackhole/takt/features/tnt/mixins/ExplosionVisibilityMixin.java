package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.ExplosionVisibility;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Optimization(
        value = "visibility",
        description = "Skip visibility rays between primed TNT when the entire path is air")
@Mixin(ServerExplosion.class)
abstract class ExplosionVisibilityMixin {
    @Shadow @Final private Entity source;
    @Shadow @Final private ServerLevel level;

    @WrapOperation(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ServerExplosion;getSeenPercent(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)F"))
    private float takt$checkVisibility(Vec3 center, Entity target, Operation<Float> original) {
        if (source instanceof PrimedTnt
                && target.getClass() == PrimedTnt.class
                && ExplosionVisibility.canSkipRaycast(level, center, target)) {
            return 1.0F;
        }
        return original.call(center, target);
    }
}
