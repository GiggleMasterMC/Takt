package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PistonStructureResolver.class)
abstract class PistonStructureResolverMixin {
    @WrapOperation(
            method = "addBranchingBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/piston/PistonStructureResolver;canStickToEachOther(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1,
            allow = 1)
    private boolean takt$skipAirBranch(
            BlockState neighbor, BlockState center, Operation<Boolean> original) {
        // addBlockLine would read the same neighbor again and return immediately for air
        return !neighbor.isAir() && original.call(neighbor, center);
    }
}
