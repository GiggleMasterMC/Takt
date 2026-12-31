package io.github.smolblackhole.takt.features.structurebounds.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.smolblackhole.takt.features.structurebounds.WorldTemplateChecks;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(PiecesContainer.class)
abstract class PiecesContainerMixin {
    @WrapMethod(method = "load")
    private static PiecesContainer takt$loadPieces(
            ListTag pieces,
            StructurePieceSerializationContext context,
            Operation<PiecesContainer> original) {
        if (pieces.size() < 2) {
            return original.call(pieces, context);
        }
        return WorldTemplateChecks.duringLoad(() -> original.call(pieces, context));
    }
}
