package io.github.smolblackhole.takt.features.templateconversion.mixins;

import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.ResourceManagerTemplateSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = StructureTemplateManager.class, remap = false)
public interface StructureTemplateManagerAccessor {
    @Accessor("resourceManagerSource")
    ResourceManagerTemplateSource takt$packSource();
}
