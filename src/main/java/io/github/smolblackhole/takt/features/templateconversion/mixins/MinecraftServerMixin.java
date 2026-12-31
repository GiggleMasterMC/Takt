package io.github.smolblackhole.takt.features.templateconversion.mixins;

import io.github.smolblackhole.takt.features.templateconversion.TemplateConversions;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MinecraftServer.class, remap = false)
abstract class MinecraftServerMixin {
    @Unique private TemplateConversions takt$conversions;

    @SuppressWarnings("unused")
    @Inject(method = "loadLevel", at = @At("HEAD"))
    private void takt$prepareTemplates(CallbackInfo callback) {
        var server = (MinecraftServer) (Object) this;
        var manager = (StructureTemplateManagerAccessor) server.getStructureTemplateManager();
        takt$conversions =
                TemplateConversions.start(server.getResourceManager(), server.getFixerUpper());
        ((TemplateConversions.Source) manager.takt$packSource())
                .takt$setConversions(takt$conversions);
    }

    @SuppressWarnings("unused")
    @Inject(method = "tickServer", at = @At("RETURN"))
    private void takt$sampleTick(CallbackInfo callback) {
        if (takt$conversions != null) {
            var server = (MinecraftServer) (Object) this;
            takt$conversions.sampleTick(server.getCurrentSmoothedTickTime(), server.isPaused());
        }
    }

    @SuppressWarnings("unused")
    @Inject(method = "stopServer", at = @At("HEAD"))
    private void takt$closeTemplates(CallbackInfo callback) {
        if (takt$conversions != null) {
            var server = (MinecraftServer) (Object) this;
            var manager = (StructureTemplateManagerAccessor) server.getStructureTemplateManager();
            ((TemplateConversions.Source) manager.takt$packSource()).takt$setConversions(null);
            takt$conversions.close();
            takt$conversions = null;
        }
    }
}
