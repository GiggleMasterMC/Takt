package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.inventory.InventoryListeners;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(InventoryListeners.class)
abstract class InventoryProbeMixin {
    @Inject(method = "candidates", at = @At("HEAD"))
    private void taktTest$countSelections(CallbackInfoReturnable<?> ci) {
        GameTestPaths.inventorySelections++;
    }
}
