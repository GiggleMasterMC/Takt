package io.github.smolblackhole.takt.gametest;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.EmptyPoolElement;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;

record JigsawFixture(ServerLevel level) {
    StructurePiece piece(BoundingBox box) {
        return new PoolElementStructurePiece(
                level.getServer().getStructureTemplateManager(),
                EmptyPoolElement.INSTANCE,
                new BlockPos(box.minX(), box.minY(), box.minZ()),
                0,
                Rotation.NONE,
                box,
                LiquidSettings.IGNORE_WATERLOGGING);
    }

    StructureStart village(List<StructurePiece> pieces) {
        var village =
                level.registryAccess()
                        .lookupOrThrow(Registries.STRUCTURE)
                        .getOrThrow(BuiltinStructures.VILLAGE_PLAINS)
                        .value();
        return new StructureStart(village, new ChunkPos(0, 0), 0, new PiecesContainer(pieces));
    }
}
