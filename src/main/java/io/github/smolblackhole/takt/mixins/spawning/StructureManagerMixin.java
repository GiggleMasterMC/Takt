package io.github.smolblackhole.takt.mixins.spawning;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(StructureManager.class)
abstract class StructureManagerMixin {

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
        if (level instanceof ServerLevel serverLevel) {
            var chunk = serverLevel.getChunkSource().getChunkNow(x, z);
            if (chunk != null && chunk.getFullStatus() == FullChunkStatus.ENTITY_TICKING) {
                // This chunk already meets a stronger loading requirement than
                // STRUCTURE_REFERENCES
                return chunk;
            }
        }
        return original.call(level, x, z, status);
    }
}
