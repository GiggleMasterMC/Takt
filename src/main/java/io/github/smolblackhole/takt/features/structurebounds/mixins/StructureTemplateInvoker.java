package io.github.smolblackhole.takt.features.structurebounds.mixins;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(StructureTemplate.class)
public interface StructureTemplateInvoker {
    @Invoker("getBoundingBox")
    static BoundingBox takt$bounds(
            BlockPos position, Rotation rotation, BlockPos pivot, Mirror mirror, Vec3i size) {
        throw new AssertionError();
    }
}
