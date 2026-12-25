package io.github.smolblackhole.takt.features.structurebounds.mixins;

import net.minecraft.resources.FileToIdConverter;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.ResourceManagerTemplateSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ResourceManagerTemplateSource.class)
public interface ResourceManagerTemplateSourceAccessor {
    @Accessor("resourceManager")
    ResourceManager takt$resources();

    @Accessor("fileToIdConverter")
    FileToIdConverter takt$templateFiles();
}
