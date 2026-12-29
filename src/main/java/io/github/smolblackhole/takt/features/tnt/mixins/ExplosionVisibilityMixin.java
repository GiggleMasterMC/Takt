package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.ExplosionSource;
import io.github.smolblackhole.takt.features.tnt.ExplosionVisibility;
import io.github.smolblackhole.takt.features.tnt.TntExplosion;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Optimization(
        value = "visibility",
        description =
                "Process TNT hits in order and skip sight rays across verified air between charges")
@Mixin(value = ServerExplosion.class, priority = 400)
abstract class ExplosionVisibilityMixin implements TntExplosion.Hooks {
    @Shadow @Final private Entity source;
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private ExplosionDamageCalculator damageCalculator;
    @Unique private boolean takt$tntSource;
    @Unique private boolean takt$ordinaryBlast;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void takt$classifyVisibilitySource(
            CallbackInfo ci, @Local(argsOnly = true) ExplosionDamageCalculator supplied) {
        takt$tntSource = ExplosionSource.isCharge(source);
        var blast = (ServerExplosion) (Object) this;
        takt$ordinaryBlast = ExplosionSource.isStandard(blast, supplied, damageCalculator);
    }

    // The mixin plugin enables this branch only after linking the installed hit callbacks
    @Unique
    private boolean takt$linkedHits() {
        return false;
    }

    @Override
    public void takt$push(Entity target, Vec3 impulse) {
        target.pushFromExplosion(impulse);
    }

    @Override
    public void takt$hit(Entity target, Entity owner) {
        target.onExplosionHit(owner);
    }

    @ModifyExpressionValue(
            method = "hurtEntities",
            at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"),
            require = 0,
            allow = 1)
    private Iterator<Entity> takt$processTargets(
            Iterator<Entity> targets, @Local(ordinal = 0) List<Entity> candidates) {
        if (!takt$ordinaryBlast || !takt$linkedHits()) return targets;
        var blast = (ServerExplosion) (Object) this;
        new TntExplosion(
                        blast,
                        damageCalculator,
                        this,
                        this instanceof TntExplosion.SkipChargeDamage)
                .hurtEntities(targets, candidates);
        return Collections.emptyIterator();
    }

    @WrapOperation(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ServerExplosion;getSeenPercent(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)F"))
    private float takt$checkVisibility(Vec3 center, Entity target, Operation<Float> original) {
        if (takt$tntSource
                && target.getClass() == PrimedTnt.class
                && ExplosionVisibility.canSkipRaycast(level, center, target)) {
            return 1.0F;
        }
        return original.call(center, target);
    }
}
