package io.github.smolblackhole.takt.integrations.lithium.mixins.explosionrays;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.explosion.BlastGeometry;
import io.github.smolblackhole.takt.features.explosionrays.TntRays;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import net.caffeinemc.mods.lithium.common.explosion.LithiumExplosion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ServerExplosion.class, priority = 1100)
abstract class ServerExplosionMixin {

    @Shadow @Final private ExplosionDamageCalculator damageCalculator;
    @Unique private boolean takt$ignoreAirCount;

    @Inject(method = "lithium$setSkipAir", at = @At("RETURN"), require = 0, remap = false)
    private void takt$restoreAirCount(CallbackInfo ci) {
        takt$ignoreAirCount = false;
    }

    @Inject(
            method = "lithium$setSkipAirWithoutCounting",
            at = @At("RETURN"),
            require = 0,
            remap = false)
    private void takt$allowEmptyResult(CallbackInfo ci) {
        takt$ignoreAirCount = ((LithiumExplosion) this).lithium$isSkippingAir();
    }

    @WrapOperation(
            method = "explode",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ServerExplosion;calculateExplodedPositions()Ljava/util/List;"))
    private List<BlockPos> takt$skipAirRays(
            ServerExplosion explosion, Operation<List<BlockPos>> original) {
        if (!takt$ignoreAirCount || !BlastGeometry.canSkipAirRays(explosion, damageCalculator)) {
            return original.call(explosion);
        }
        TntRays.consumeStrengths(explosion.level().getRandom());
        return new ObjectArrayList<>();
    }
}
