package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.config.Optimization;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Optimization(
        value = "damage",
        enabledByDefault = false,
        description =
                "Skip damage calls between primed TNT with the standard calculator. Keep knockback")
@Mixin(ServerExplosion.class)
abstract class ExplosionDamageMixin {
    @Shadow @Final private Entity source;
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
                && source != null
                && source.getClass() == PrimedTnt.class
                && damageCalculator.getClass() == EntityBasedExplosionDamageCalculator.class) {
            return false;
        }
        return damage;
    }
}
