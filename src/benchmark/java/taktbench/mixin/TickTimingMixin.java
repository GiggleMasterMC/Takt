package taktbench.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.TickBench;

@ProbeMixin("*")
@Mixin(MinecraftServer.class)
abstract class TickTimingMixin {

    @Inject(method = "logTickMethodTime", at = @At("HEAD"))
    private void taktbench$recordTick(long tickStart, CallbackInfo info) {
        // Vanilla has just written tickServer's duration into the ring, even without debug logging
        TickBench.recordTick((MinecraftServer) (Object) this, tickStart);
    }
}
