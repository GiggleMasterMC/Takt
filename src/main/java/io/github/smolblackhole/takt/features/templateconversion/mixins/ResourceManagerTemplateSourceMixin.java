package io.github.smolblackhole.takt.features.templateconversion.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.DataFixer;
import io.github.smolblackhole.takt.features.templateconversion.TemplateConversions;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.ResourceManagerTemplateSource;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.TemplateSource;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ResourceManagerTemplateSource.class, remap = false)
abstract class ResourceManagerTemplateSourceMixin extends TemplateSource
        implements TemplateConversions.Source {
    @Shadow private ResourceManager resourceManager;
    @Shadow @Final private FileToIdConverter fileToIdConverter;
    @Unique private volatile TemplateConversions takt$conversions;

    protected ResourceManagerTemplateSourceMixin(DataFixer fixer, HolderGetter<Block> blocks) {
        super(fixer, blocks);
    }

    @Override
    @Nullable
    public StructureTemplate takt$loadLayout(Identifier id) {
        var conversions = takt$conversions;
        if (conversions == null) {
            return null;
        }
        try {
            var bytes = conversions.layout(fileToIdConverter.idToFile(id), resourceManager);
            return bytes == null
                    ? null
                    : load(() -> new ByteArrayInputStream(bytes), false, ignored -> {})
                            .orElse(null);
        } catch (IOException | RuntimeException unavailable) {
            // Let the regular loader handle an unreadable or replaced resource
            return null;
        }
    }

    @Override
    public void takt$setConversions(@Nullable TemplateConversions conversions) {
        takt$conversions = conversions;
    }

    @SuppressWarnings("unused")
    @Inject(method = "setResourceManager", at = @At("RETURN"))
    private void takt$reloadTemplates(ResourceManager resources, CallbackInfo callback) {
        var conversions = takt$conversions;
        if (conversions != null) {
            conversions.reload(resources);
        }
    }

    @SuppressWarnings("unused")
    @WrapOperation(
            method = "lambda$load$0",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/packs/resources/ResourceManager;open(Lnet/minecraft/resources/Identifier;)Ljava/io/InputStream;"))
    private InputStream takt$openTemplate(
            ResourceManager resources, Identifier file, Operation<InputStream> original)
            throws IOException {
        var input = original.call(resources, file);
        var conversions = takt$conversions;
        return conversions == null ? input : conversions.resolve(file, input);
    }
}
