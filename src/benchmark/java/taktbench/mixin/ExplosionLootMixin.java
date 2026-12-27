package taktbench.mixin;

import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.ProbeMixin;
import taktbench.tnt.DropStats;

@ProbeMixin("explosion-drops")
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class ExplosionLootMixin {
    @Inject(method = "getDrops", at = @At("HEAD"))
    private void beginLoot(CallbackInfoReturnable<?> callback) {
        DropStats.startPhase(DropStats.Phase.LOOT);
    }

    @Inject(method = "getDrops", at = @At("RETURN"))
    private void endLoot(CallbackInfoReturnable<?> callback) {
        DropStats.finishPhase(DropStats.Phase.LOOT);
    }
}
