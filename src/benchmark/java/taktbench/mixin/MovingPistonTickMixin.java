package taktbench.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.pistons.FarmStats;

@ProbeMixin("piston-movement")
@Mixin(PistonMovingBlockEntity.class)
abstract class MovingPistonTickMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private static void recordTick(
            Level level,
            BlockPos pos,
            BlockState state,
            PistonMovingBlockEntity piston,
            CallbackInfo ci) {
        FarmStats.ticked(pos.asLong(), piston.isExtending());
    }
}
