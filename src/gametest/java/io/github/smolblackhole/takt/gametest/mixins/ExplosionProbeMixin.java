package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerExplosion.class)
abstract class ExplosionProbeMixin {
    @Inject(method = "calculateExplodedPositions", at = @At("HEAD"))
    private void taktTest$countRayLoops(CallbackInfoReturnable<?> ci) {
        GameTestPaths.rayLoops++;
    }

    @Inject(method = "getSeenPercent", at = @At("HEAD"))
    private static void taktTest$countSightChecks(CallbackInfoReturnable<Float> ci) {
        GameTestPaths.sightChecks++;
    }

    @Inject(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ExplosionDamageCalculator;getEntityDamageAmount(Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/entity/Entity;F)F"))
    private void taktTest$countDamageCalls(CallbackInfo ci) {
        GameTestPaths.damageCalls++;
    }
}
