package taktbench.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.ProbeMixin;
import taktbench.pistons.FarmStats;

@ProbeMixin("piston-movement")
@Mixin(PistonStructureResolver.class)
abstract class ResolveMixin {
    @Unique private long taktbench$start;

    @Inject(method = "resolve", at = @At("HEAD"))
    private void beginResolution(CallbackInfoReturnable<Boolean> info) {
        taktbench$start = System.nanoTime();
    }

    @Inject(method = "resolve", at = @At("RETURN"))
    private void endResolution(CallbackInfoReturnable<Boolean> info) {
        FarmStats.resolved(System.nanoTime() - taktbench$start, info.getReturnValueZ());
    }

    // The branch center is always sticky. Only side reads can return air
    @ModifyExpressionValue(
            method = "addBranchingBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState countAirNeighbors(BlockState state) {
        if (state.isAir()) {
            FarmStats.airNeighbor();
        }
        return state;
    }
}
