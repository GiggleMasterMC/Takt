package taktbench.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.ProbeMixin;
import taktbench.WaveStats;

@ProbeMixin("tnt-waves")
@Mixin(ServerLevel.class)
abstract class WaveSpawnMixin {
    @Inject(method = "addFreshEntity", at = @At("RETURN"))
    private void countTnt(Entity entity, CallbackInfoReturnable<Boolean> callback) {
        if (entity.getClass() == PrimedTnt.class && callback.getReturnValueZ()) WaveStats.spawn();
    }
}
