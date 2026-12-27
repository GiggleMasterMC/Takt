package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PistonStructureResolver.class)
abstract class PistonResolverProbeMixin {
    @Inject(method = "resolve", at = @At("HEAD"))
    private void taktTest$countResolutions(CallbackInfoReturnable<Boolean> ci) {
        GameTestPaths.pistonResolutions++;
    }
}
