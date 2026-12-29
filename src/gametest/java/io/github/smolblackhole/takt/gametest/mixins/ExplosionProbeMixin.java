package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerExplosion.class)
abstract class ExplosionProbeMixin {
    // Carpet's optimizedTNT can supply the block list before either ray loop runs
    @Inject(method = "calculateExplodedPositions", at = @At("HEAD"), cancellable = true)
    private void taktTest$overrideRays(CallbackInfoReturnable<List<BlockPos>> ci) {
        var source = GameTestPaths.rayOverrideSource;
        if (source != null && ((ServerExplosion) (Object) this).getDirectSourceEntity() == source) {
            GameTestPaths.rayOverrideCalls++;
            ci.setReturnValue(new ArrayList<>());
        }
    }

    // Count only calls that reach the ray calculation after both overrides
    @Inject(method = "calculateExplodedPositions", at = @At("HEAD"), order = 1200)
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
    private void takt$mirrorDamageCalls(CallbackInfo ci) {
        GameTestPaths.damageCalls++;
    }
}
