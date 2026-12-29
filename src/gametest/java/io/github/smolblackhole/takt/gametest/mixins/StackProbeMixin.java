package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.tnt.TntStack;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TntStack.class)
abstract class StackProbeMixin {
    @Inject(method = "visitGroups", at = @At("HEAD"))
    private void taktTest$countPartialQueries(CallbackInfoReturnable<?> ci) {
        GameTestPaths.partialStackVisits++;
    }

    @Inject(
            method = "visitGroups",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/entity/EntityAccess;getBoundingBox()Lnet/minecraft/world/phys/AABB;"))
    private void taktTest$countPartialChecks(CallbackInfoReturnable<?> ci) {
        GameTestPaths.partialBoxChecks++;
    }
}
