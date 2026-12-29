package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.tnt.BlastGeometry;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlastGeometry.class)
abstract class BlastGeometryProbeMixin {
    @Inject(method = "inspectSection", at = @At("HEAD"))
    private static void taktTest$countSectionScans(CallbackInfoReturnable<Boolean> ci) {
        GameTestPaths.blastSectionScans++;
    }

    @Inject(
            method = {"isAir", "inspect"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerChunkCache;getChunkNow(II)Lnet/minecraft/world/level/chunk/LevelChunk;"))
    private static void taktTest$countChunkLookups(CallbackInfoReturnable<?> ci) {
        GameTestPaths.blastChunkLookups++;
    }
}
