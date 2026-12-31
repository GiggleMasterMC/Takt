package io.github.smolblackhole.takt.features.structurebounds;

import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

public interface TemplateSizeLookup {
    @Nullable
    Vec3i takt$verifiedSize(Identifier id);

    @Nullable
    StructureTemplate takt$layout(Identifier id);
}
