package io.github.smolblackhole.takt.features.spawning.mixins;

import io.github.smolblackhole.takt.features.spawning.StructurePieceIndex;
import java.util.List;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(StructureStart.class)
abstract class StructureStartMixin implements StructurePieceIndex.Source {
    @Shadow
    public abstract Structure getStructure();

    @Shadow
    public abstract List<StructurePiece> getPieces();

    @Unique private boolean takt$indexChecked;
    @Unique private StructurePieceIndex takt$index;

    @Override
    @Nullable
    public StructurePieceIndex takt$pieceIndex() {
        if (takt$indexChecked) {
            return takt$index;
        }
        takt$indexChecked = true;
        var structure = getStructure();
        // Vanilla jigsaw positions its pieces before publishing the start
        if (structure != null && structure.getClass() == JigsawStructure.class) {
            takt$index = StructurePieceIndex.forJigsaw(getPieces());
        }
        return takt$index;
    }
}
