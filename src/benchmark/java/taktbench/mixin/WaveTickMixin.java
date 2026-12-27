package taktbench.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.WaveStats;

@ProbeMixin("tnt-waves")
@Mixin(MinecraftServer.class)
abstract class WaveTickMixin {
    @Inject(method = "tickServer", at = @At("HEAD"))
    private void beginTick(CallbackInfo info) {
        WaveStats.beginTick();
    }
}
