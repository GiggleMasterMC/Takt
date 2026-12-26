package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.watercurrent.WaterCurrent;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WaterCurrent.class)
abstract class WaterCurrentProbeMixin {
    @Inject(method = "straight", at = @At("RETURN"))
    private static void taktTest$countStraightCurrents(CallbackInfoReturnable<Vec3> ci) {
        if (ci.getReturnValue() != null) {
            GameTestPaths.straightCurrents++;
        }
    }
}
