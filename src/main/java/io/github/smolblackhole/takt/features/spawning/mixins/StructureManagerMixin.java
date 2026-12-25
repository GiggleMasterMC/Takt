package io.github.smolblackhole.takt.features.spawning.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.features.spawning.StructurePieceIndex;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(StructureManager.class)
abstract class StructureManagerMixin {
    @Shadow @Final private LevelAccessor level;

    @WrapOperation(
            method = "getAllStructuresAt(III)Ljava/util/Map;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/LevelAccessor;"
                                            + "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;)"
                                            + "Lnet/minecraft/world/level/chunk/ChunkAccess;"))
    private ChunkAccess takt$reuseReadyStructureChunk(
            LevelAccessor level,
            int x,
            int z,
            ChunkStatus status,
            Operation<ChunkAccess> original) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return original.call(level, x, z, status);
        }
        // getChunkNow returns null off the server thread
        var chunk = serverLevel.getChunkSource().getChunkNow(x, z);
        if (chunk == null || chunk.getFullStatus() != FullChunkStatus.ENTITY_TICKING) {
            return original.call(level, x, z, status);
        }
        // Entity-ticking chunks already have structure references
        return chunk;
    }

    @WrapOperation(
            method =
                    "structureHasPieceAt(Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/levelgen/structure/StructureStart;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/StructureManager;"
                                            + "structureHasPieceAt(IIILnet/minecraft/world/level/"
                                            + "levelgen/structure/StructureStart;)Z"))
    private boolean takt$findLargeStructurePiece(
            StructureManager manager,
            int x,
            int y,
            int z,
            StructureStart start,
            Operation<Boolean> original) {
        if (!(level instanceof ServerLevel serverLevel)
                || !serverLevel.getServer().isSameThread()) {
            return original.call(manager, x, y, z, start);
        }
        var index = ((StructurePieceIndex.Source) (Object) start).takt$pieceIndex();
        if (index == null) {
            return original.call(manager, x, y, z, start);
        }
        return index.contains(x, y, z);
    }
}
