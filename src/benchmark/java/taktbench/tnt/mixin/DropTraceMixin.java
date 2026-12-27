package taktbench.tnt.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.tnt.TntScenario;

@Mixin(ServerLevel.class)
abstract class DropTraceMixin {
    @Inject(method = "addFreshEntity", at = @At("RETURN"))
    private void recordDrop(Entity entity, CallbackInfoReturnable<Boolean> callback) {
        var trace = TntScenario.active;
        if (trace != null && entity instanceof ItemEntity item && callback.getReturnValueZ())
            trace.drop(item);
    }
}
