package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.BlastGeometry;
import io.github.smolblackhole.takt.features.tnt.TntRays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Optimization(
        value = "rays",
        description =
                "Trace TNT through verified air with precomputed steps and preserve vanilla block order")
@Mixin(ServerExplosion.class)
abstract class ExplosionRaysMixin {

    @Shadow @Final private ExplosionDamageCalculator damageCalculator;

    // Only the vanilla loop enters this branch. Lithium sets its outer bound to zero
    @Inject(
            method = "calculateExplodedPositions",
            at =
                    @At(
                            value = "JUMP",
                            opcode = Opcodes.IF_ICMPGE,
                            ordinal = 0,
                            shift = At.Shift.AFTER),
            cancellable = true,
            require = 0,
            allow = 1)
    private void takt$traceAir(
            CallbackInfoReturnable<List<BlockPos>> result, @Local(ordinal = 1) int x) {
        if (x != 0) {
            return;
        }
        var explosion = (ServerExplosion) (Object) this;
        var space = BlastGeometry.find(explosion, damageCalculator);
        if (space != null) {
            result.setReturnValue(
                    TntRays.trace(explosion.center(), space, explosion.level().getRandom()));
        }
    }
}
