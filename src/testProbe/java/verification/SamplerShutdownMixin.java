package verification;

import io.github.smolblackhole.takt.features.diagnostics.TickSampler;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class SamplerShutdownMixin {
    @Inject(method = "stopServer", at = @At("RETURN"))
    private void checkSamplerStopped(CallbackInfo info) {
        if (this instanceof TickSampler.Source source
                && source.takt$tickSampler().progress() == null) {
            System.out.println("SAMPLER_SHUTDOWN_OK");
        }
    }
}
