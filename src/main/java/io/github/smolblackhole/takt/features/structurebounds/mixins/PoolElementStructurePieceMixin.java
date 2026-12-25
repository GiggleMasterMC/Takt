package io.github.smolblackhole.takt.features.structurebounds.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.features.structurebounds.TemplateSizeLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pools.LegacySinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PoolElementStructurePiece.class)
abstract class PoolElementStructurePieceMixin {
    @WrapOperation(
            method =
                    "<init>(Lnet/minecraft/world/level/levelgen/structure/pieces/StructurePieceSerializationContext;Lnet/minecraft/nbt/CompoundTag;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/levelgen/structure/pools/StructurePoolElement;getBoundingBox(Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Rotation;)Lnet/minecraft/world/level/levelgen/structure/BoundingBox;"))
    private BoundingBox takt$restoreVerifiedBounds(
            StructurePoolElement element,
            StructureTemplateManager templates,
            BlockPos position,
            Rotation rotation,
            Operation<BoundingBox> original) {
        var type = element.getClass();
        if (type == SinglePoolElement.class || type == LegacySinglePoolElement.class) {
            var id = ((SinglePoolElementAccessor) element).takt$template().left().orElse(null);
            if (id != null) {
                var size = ((TemplateSizeLookup) templates).takt$verifiedSize(id);
                if (size != null) {
                    // The saved box may include expansion or describe an older template
                    return StructureTemplateInvoker.takt$bounds(
                            position, rotation, BlockPos.ZERO, Mirror.NONE, size);
                }
            }
        }
        return original.call(element, templates, position, rotation);
    }
}
