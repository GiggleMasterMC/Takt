package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(
        targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity",
        priority = 1100)
abstract class BorderProbeMixin {
    @Inject(
            method = "startWorldBorderCaching",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/border/WorldBorder;addListener(Lnet/minecraft/world/level/border/BorderChangeListener;)V"),
            require = 0,
            remap = false)
    private void taktTest$countListeners(CallbackInfo ci) {
        GameTestPaths.borderListeners++;
    }
}
