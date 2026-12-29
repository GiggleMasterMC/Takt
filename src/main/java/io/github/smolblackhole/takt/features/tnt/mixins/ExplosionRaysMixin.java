package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.BlastGeometry;
import io.github.smolblackhole.takt.features.tnt.ExplosionSource;
import io.github.smolblackhole.takt.features.tnt.TntRays;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Optimization(
        value = "rays",
        description =
                "Trace TNT rays in block order and delegate counted or terrain rays to Lithium when active")
@Mixin(value = ServerExplosion.class, priority = 400)
abstract class ExplosionRaysMixin {

    @Shadow @Final private ExplosionDamageCalculator damageCalculator;

    @Unique private boolean takt$ordinaryRays;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void takt$classifyRays(
            CallbackInfo ci, @Local(argsOnly = true) ExplosionDamageCalculator supplied) {
        takt$ordinaryRays =
                ExplosionSource.isStandard(
                        (ServerExplosion) (Object) this, supplied, damageCalculator);
    }

    @Unique
    private boolean takt$linkedRays() {
        return false;
    }

    // Fill the original set and let the method build and publish its result, including RETURN hooks
    @ModifyVariable(
            method = "calculateExplodedPositions",
            at = @At("STORE"),
            ordinal = 1,
            require = 0,
            allow = 1)
    private int takt$traceRays(int first, @Local Set<BlockPos> positions) {
        if (!takt$linkedRays()
                || first != 0
                || positions == null
                || positions.getClass() != HashSet.class
                || !positions.isEmpty()) return first;
        var blast = (ServerExplosion) (Object) this;
        var space = BlastGeometry.find(blast, damageCalculator);
        if (space != null) {
            TntRays.trace(blast.center(), space, blast.level().getRandom(), positions);
        } else if (takt$ordinaryRays && BlastGeometry.isLoaded(blast)) {
            TntRays.traceTerrain(blast, damageCalculator, positions);
        } else {
            return first;
        }
        return 16;
    }
}
