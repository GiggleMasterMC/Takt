package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.tnt.TntFloor;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TntFloor.class)
abstract class TntFloorProbeMixin {
    @Inject(
            method = "blockSweep",
            at = @At(value = "NEW", target = "net/minecraft/world/phys/AABB"))
    private static void taktTest$countFloorSweeps(CallbackInfoReturnable<AABB> result) {
        GameTestPaths.tntFloorSweeps++;
    }
}
