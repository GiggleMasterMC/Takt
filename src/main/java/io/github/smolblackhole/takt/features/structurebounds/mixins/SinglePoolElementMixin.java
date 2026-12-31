package io.github.smolblackhole.takt.features.structurebounds.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.features.structurebounds.TemplateSizeLookup;
import net.minecraft.world.level.levelgen.structure.pools.LegacySinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SinglePoolElement.class, remap = false)
abstract class SinglePoolElementMixin {
    // Keep placement, palette selection and the caller's shuffle on their original paths
    @SuppressWarnings("unused")
    @WrapOperation(
            method = {"getShuffledJigsawBlocks", "getSize", "getBoundingBox"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/structure/pools/SinglePoolElement;getTemplate(Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;)Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;"),
            require = 3)
    private StructureTemplate takt$layoutQuery(
            SinglePoolElement element,
            StructureTemplateManager manager,
            Operation<StructureTemplate> original) {
        var type = element.getClass();
        if (type == SinglePoolElement.class || type == LegacySinglePoolElement.class) {
            var id = ((SinglePoolElementAccessor) element).takt$template().left().orElse(null);
            if (id != null) {
                var layout = ((TemplateSizeLookup) manager).takt$layout(id);
                if (layout != null) {
                    return layout;
                }
            }
        }
        return original.call(element, manager);
    }
}
