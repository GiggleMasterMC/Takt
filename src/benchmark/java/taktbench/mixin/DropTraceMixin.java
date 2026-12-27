package taktbench.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.ProbeMixin;
import taktbench.tnt.DropStats;
import taktbench.tnt.TntScenario;

@ProbeMixin({"tnt", "explosion-drops"})
@Mixin(ServerLevel.class)
abstract class DropTraceMixin {
    @Inject(method = "addFreshEntity", at = @At("RETURN"))
    private void recordDrop(Entity entity, CallbackInfoReturnable<Boolean> callback) {
        if (!(entity instanceof ItemEntity item) || !callback.getReturnValueZ()) return;
        var trace = TntScenario.active;
        if (trace != null) trace.drop(item);
        DropStats.spawned(item);
    }
}
