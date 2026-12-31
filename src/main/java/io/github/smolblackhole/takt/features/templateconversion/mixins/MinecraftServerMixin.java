package io.github.smolblackhole.takt.features.templateconversion.mixins;

import io.github.smolblackhole.takt.features.templateconversion.TemplateConversions;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin {
    @Unique private TemplateConversions takt$conversions;

    @Inject(method = "loadLevel", at = @At("HEAD"))
    private void takt$prepareTemplates(CallbackInfo callback) {
        var server = (MinecraftServer) (Object) this;
        var manager = (StructureTemplateManagerAccessor) server.getStructureTemplateManager();
        takt$conversions =
                TemplateConversions.start(server.getResourceManager(), server.getFixerUpper());
        ((TemplateConversions.Source) manager.takt$packSource())
                .takt$setConversions(takt$conversions);
    }

    @Inject(method = "stopServer", at = @At("RETURN"))
    private void takt$closeTemplates(CallbackInfo callback) {
        if (takt$conversions != null) {
            takt$conversions.close();
        }
    }
}
