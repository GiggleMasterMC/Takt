package io.github.smolblackhole.takt.features.diagnostics.mixins;

import io.github.smolblackhole.takt.features.diagnostics.TickSampler;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin implements TickSampler.Source {
    @Unique private TickSampler takt$sampler;

    @Override
    public TickSampler takt$tickSampler() {
        if (takt$sampler == null) {
            takt$sampler = new TickSampler();
        }
        return takt$sampler;
    }

    @Inject(method = "logTickMethodTime", at = @At("HEAD"))
    private void takt$completedTick(long tickStart, CallbackInfo info) {
        // Vanilla has filled the tick-time ring here even when its debug logger is off
        if (takt$sampler != null) {
            takt$sampler.completedTick((MinecraftServer) (Object) this);
        }
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void takt$cancelSampleOnShutdown(CallbackInfo info) {
        if (takt$sampler != null) {
            takt$sampler.cancel();
        }
    }
}
