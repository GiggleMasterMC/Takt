package io.github.smolblackhole.takt.features.explosionrays.mixins;

import io.github.smolblackhole.takt.features.explosionrays.BlastSpace;
import io.github.smolblackhole.takt.features.explosionrays.TntRays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerExplosion.class)
abstract class ServerExplosionMixin {

    @Shadow @Final private ExplosionDamageCalculator damageCalculator;
    @Unique private boolean takt$checkedSpace;

    // Lithium skips this loop. Check the first vanilla ray before its random draw
    @Inject(
            method = "calculateExplodedPositions",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;sqrt(D)D"),
            cancellable = true,
            require = 0)
    private void takt$traceAir(CallbackInfoReturnable<List<BlockPos>> result) {
        if (takt$checkedSpace) {
            return;
        }
        takt$checkedSpace = true;
        var explosion = (ServerExplosion) (Object) this;
        var space = BlastSpace.find(explosion, damageCalculator);
        if (space != null) {
            result.setReturnValue(
                    TntRays.trace(explosion.center(), space, explosion.level().getRandom()));
        }
    }
}
