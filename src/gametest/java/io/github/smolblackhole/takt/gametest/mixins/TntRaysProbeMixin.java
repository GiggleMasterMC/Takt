package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.tnt.TntRays;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TntRays.class)
abstract class TntRaysProbeMixin {
    @Inject(method = "traceTerrain", at = @At("HEAD"))
    private static void taktTest$countTerrain(CallbackInfo ci) {
        GameTestPaths.terrainLoops++;
    }
}
