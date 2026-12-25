package io.github.smolblackhole.takt.features.diagnostics.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.smolblackhole.takt.features.diagnostics.TemplateLoadSample;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(StructureTemplateManager.class)
abstract class StructureTemplateManagerMixin implements TemplateLoadSample.Source {
    @Unique private volatile TemplateLoadSample takt$templateLoadSample;

    @Override
    public void takt$setTemplateLoadSample(TemplateLoadSample sample) {
        takt$templateLoadSample = sample;
    }

    @WrapMethod(method = "tryLoad")
    private Optional<StructureTemplate> takt$observeLoad(
            Identifier id, Operation<Optional<StructureTemplate>> original) {
        var sample = takt$templateLoadSample;
        if (sample == null) {
            return original.call(id);
        }
        return sample.observe(id, () -> original.call(id));
    }

    @Inject(method = "onResourceManagerReload", at = @At("RETURN"))
    private void takt$observeReload(ResourceManager resources, CallbackInfo info) {
        var sample = takt$templateLoadSample;
        if (sample != null) {
            sample.recordReload();
        }
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void takt$observeRemoval(Identifier id, CallbackInfo info) {
        var sample = takt$templateLoadSample;
        if (sample != null) {
            sample.recordRemoval();
        }
    }
}
