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
        description =
                "Skip damage calls between primed TNT with the standard calculator. Keep knockback")
@Mixin(value = ServerExplosion.class, priority = 350)
abstract class ExplosionDamageMixin implements TntExplosion.DamagePolicy {
    @Shadow @Final private Entity source;
    @Shadow @Final private ExplosionDamageCalculator damageCalculator;
    @Unique private boolean takt$standardCharge;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void takt$classifySource(
            CallbackInfo ci, @Local(argsOnly = true) ExplosionDamageCalculator supplied) {
        // A supplied calculator can belong to another entity even with the same class
        takt$standardCharge =
                takt$linkedDamage()
                        && supplied == null
                        && ExplosionSource.isEntityBasedTnt(source, damageCalculator)
                        && !(source instanceof TntExplosion.DamageHooks)
                        && !(damageCalculator instanceof TntExplosion.DamageHooks);
    }

    @Unique
    private boolean takt$linkedDamage() {
        return false;
    }

    @Override
    public boolean takt$skipChargeDamage() {
        return takt$standardCharge;
    }

    @ModifyExpressionValue(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ExplosionDamageCalculator;shouldDamageEntity(Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/entity/Entity;)Z"),
            require = 0)
    private boolean takt$shouldDamageTarget(boolean damage, @Local Entity target) {
        // The installed loop still runs when visibility is disabled
        return damage && (!takt$standardCharge || target.getClass() != PrimedTnt.class);
    }
}
