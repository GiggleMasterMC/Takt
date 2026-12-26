package io.github.smolblackhole.takt.features.explosionvisibility.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.explosionvisibility.ExplosionVisibility;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerExplosion.class)
abstract class ServerExplosionMixin {
    @Shadow @Final private Entity source;
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private ExplosionDamageCalculator damageCalculator;

    @ModifyExpressionValue(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ExplosionDamageCalculator;shouldDamageEntity(Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean takt$shouldDamageTarget(boolean damage, @Local Entity target) {
        // PrimedTnt.hurtServer always returns false. The knockback path runs independently
        if (damage
                && target.getClass() == PrimedTnt.class
                && source instanceof PrimedTnt
                && damageCalculator.getClass() == EntityBasedExplosionDamageCalculator.class) {
            return false;
        }
        return damage;
    }

    @WrapOperation(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ServerExplosion;getSeenPercent(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)F"))
    private float takt$checkVisibility(Vec3 center, Entity target, Operation<Float> original) {
        if (source instanceof PrimedTnt
                && target instanceof PrimedTnt tnt
                && ExplosionVisibility.clearSection(level, center, tnt)) {
            return 1.0F;
        }
        return original.call(center, target);
    }
}
