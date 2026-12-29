package taktbench.mixin;

import java.util.List;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.ProbeMixin;
import taktbench.tnt.CarpetTntScenario;

@ProbeMixin("tnt-carpet")
@Pseudo
@Mixin(targets = "carpet.helpers.OptimizedExplosion", remap = false)
abstract class CarpetRayMixin {
    @Inject(method = "doExplosionA", at = @At("RETURN"))
    private static void recordBlocks(CallbackInfoReturnable<List<BlockPos>> result) {
        var trace = CarpetTntScenario.active;
        if (trace != null) trace.collected(result.getReturnValue());
    }
}
