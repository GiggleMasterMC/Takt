package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.pistonmovement.PistonSweep;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PistonSweep.class, remap = false)
abstract class PistonSweepProbeMixin {
    @Inject(method = "candidates", at = @At("RETURN"))
    private static void taktTest$countSweeps(CallbackInfoReturnable<PistonSweep.Bounds> cir) {
        if (cir.getReturnValue() != null) GameTestPaths.trimmedSweeps++;
    }
}
