package io.github.smolblackhole.takt.features.portals.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.BlockUtil;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.PortalForcer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PortalForcer.class)
abstract class PortalForcerMixin {
    // The search walks sixteen blocks out, and frame checks extend two blocks past a candidate
    @Unique private static final int TAKT$SEARCH_FOOTPRINT = 16 + 2;

    @Shadow @Final private ServerLevel level;
    @Unique private boolean takt$reuseChunks;
    @Unique private LevelChunk takt$recentChunk;

    @WrapMethod(method = "createPortal")
    private Optional<BlockUtil.FoundRectangle> takt$releaseChunkAfterPortalSearch(
            BlockPos origin,
            Direction.Axis axis,
            Operation<Optional<BlockUtil.FoundRectangle>> original) {
        boolean previous = takt$reuseChunks;
        takt$recentChunk = null;
        takt$reuseChunks = level.getServer().isSameThread() && takt$searchAreaReady(origin);
        try {
            return original.call(origin, axis);
        } finally {
            takt$recentChunk = null;
            takt$reuseChunks = previous;
        }
    }

    @Unique
    private boolean takt$searchAreaReady(BlockPos origin) {
        // Keep the original load order when any part of the search can need chunk loading
        var source = level.getChunkSource();
        int minX = SectionPos.blockToSectionCoord(origin.getX() - TAKT$SEARCH_FOOTPRINT);
        int maxX = SectionPos.blockToSectionCoord(origin.getX() + TAKT$SEARCH_FOOTPRINT);
        int minZ = SectionPos.blockToSectionCoord(origin.getZ() - TAKT$SEARCH_FOOTPRINT);
        int maxZ = SectionPos.blockToSectionCoord(origin.getZ() + TAKT$SEARCH_FOOTPRINT);
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                if (source.getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    @WrapOperation(
            method = "createPortal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;"
                                            + "getHeight(Lnet/minecraft/world/level/levelgen/Heightmap$Types;II)I"))
    private int takt$readPortalColumnHeight(
            ServerLevel level,
            Heightmap.Types heightmap,
            int x,
            int z,
            Operation<Integer> original) {
        // A chunk lookup can pump queued work, so don't carry a chunk across it
        takt$recentChunk = null;
        return original.call(level, heightmap, x, z);
    }

    @WrapOperation(
            method = {"canPortalReplaceBlock", "canHostFrame"},
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;"
                                            + "getBlockState(Lnet/minecraft/core/BlockPos;)"
                                            + "Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState takt$readPortalCandidate(
            ServerLevel level, BlockPos pos, Operation<BlockState> original) {
        if (!takt$reuseChunks || !level.isInValidBounds(pos)) {
            return original.call(level, pos);
        }

        int chunkX = SectionPos.blockToSectionCoord(pos.getX());
        int chunkZ = SectionPos.blockToSectionCoord(pos.getZ());
        var chunk = takt$recentChunk;
        if (chunk != null && chunk.getPos().x() == chunkX && chunk.getPos().z() == chunkZ) {
            return chunk.getBlockState(pos);
        }

        // Let vanilla load the chunk on a miss, then borrow the ready chunk for subsequent reads
        takt$recentChunk = null;
        var state = original.call(level, pos);
        takt$recentChunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        return state;
    }
}
