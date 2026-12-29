package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.ExplosionSource;
import io.github.smolblackhole.takt.features.tnt.TntExplosion;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Optimization(
        value = "damage",
        enabledByDefault = false,
        description =
                "Skip damage calls between primed TNT with the standard calculator. Keep knockback")
@Mixin(ServerExplosion.class)
abstract class ExplosionDamageMixin implements TntExplosion.SkipChargeDamage {
    @Shadow @Final private Entity source;
    @Shadow @Final private ExplosionDamageCalculator damageCalculator;
    @Unique private boolean takt$standardCharge;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void takt$classifySource(
            CallbackInfo ci, @Local(argsOnly = true) ExplosionDamageCalculator supplied) {
        // A supplied calculator can belong to another entity even with the same class
        takt$standardCharge =
                supplied == null && ExplosionSource.isEntityBasedTnt(source, damageCalculator);
    }

    @ModifyExpressionValue(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ExplosionDamageCalculator;shouldDamageEntity(Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean takt$shouldDamageTarget(boolean damage, @Local Entity target) {
        // PrimedTnt.hurtServer always returns false. The knockback path runs independently
        return damage && (!takt$standardCharge || target.getClass() != PrimedTnt.class);
    }
}
