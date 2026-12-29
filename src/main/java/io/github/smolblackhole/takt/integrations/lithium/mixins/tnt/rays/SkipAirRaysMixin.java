package io.github.smolblackhole.takt.integrations.lithium.mixins.tnt.rays;

import io.github.smolblackhole.takt.features.tnt.BlastGeometry;
import io.github.smolblackhole.takt.features.tnt.TntRays;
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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerExplosion.class, priority = 1100)
abstract class SkipAirRaysMixin {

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

    // Let Carpet's optimizedTNT and other default-order HEAD hooks supply their block list first
    @Inject(
            method = "calculateExplodedPositions",
            at = @At("HEAD"),
            order = 1100,
            cancellable = true)
    private void takt$skipAirRays(CallbackInfoReturnable<List<BlockPos>> result) {
        if (!takt$ignoreAirCount) return;
        var explosion = (ServerExplosion) (Object) this;
        if (!BlastGeometry.canSkipAirRays(explosion, damageCalculator)) return;
        TntRays.consumeStrengths(explosion.level().getRandom());
        result.setReturnValue(new ObjectArrayList<>());
    }
}
