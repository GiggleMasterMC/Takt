package io.github.smolblackhole.takt.gametest.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.tnt.TntExplosion;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TntExplosion.class)
abstract class TntExplosionProbeMixin {
    @Inject(method = "interactWithBlocks", at = @At("HEAD"))
    private static void taktTest$countBlocks(CallbackInfo ci) {
        GameTestPaths.blockLoops++;
    }

    @Inject(method = "hurtEntities", at = @At("HEAD"))
    private void taktTest$countLoops(CallbackInfo ci) {
        GameTestPaths.tntLoops++;
    }

    @ModifyExpressionValue(
            method = "processTarget",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"))
    private double taktTest$adjustRange(double squared, @Local(argsOnly = true) Entity target) {
        return target == GameTestPaths.adjustedRange ? squared * 4 : squared;
    }

    @WrapOperation(
            method = "hit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lio/github/smolblackhole/takt/features/tnt/TntExplosion$Hooks;takt$push(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)V"))
    private void taktTest$cancelPush(
            TntExplosion.Hooks hooks, Entity target, Vec3 push, Operation<Void> original) {
        if (target != GameTestPaths.cancelledPush) original.call(hooks, target, push);
    }

    @Inject(
            method = "hit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ExplosionDamageCalculator;getEntityDamageAmount(Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/entity/Entity;F)F"))
    private void taktTest$countDamageCalls(CallbackInfo ci) {
        GameTestPaths.damageCalls++;
    }
}
