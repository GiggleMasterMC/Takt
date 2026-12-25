package io.github.smolblackhole.takt.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.chunk.status.ChunkStatus;

public final class PortalGameTests {
    private static final int SEARCH_FOOTPRINT = 18;
    private static final int PLATFORM_RADIUS = 2;

    @GameTest
    public void createsAnAxisAlignedPortalOnReadyChunks(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(2, 2, 2));
        loadSearchArea(level, origin);
        installPlatform(level, origin);

        var rectangle = level.getPortalForcer().createPortal(origin, Direction.Axis.X);
        helper.assertTrue(rectangle.isPresent(), "A clear supported platform must host a portal");
        var portal = rectangle.orElseThrow();
        helper.assertValueEqual(portal.axis1Size, 2, "Portal width");
        helper.assertValueEqual(portal.axis2Size, 3, "Portal height");

        for (int width = 0; width < portal.axis1Size; width++) {
            for (int height = 0; height < portal.axis2Size; height++) {
                var pos = portal.minCorner.offset(width, height, 0);
                var state = level.getBlockState(pos);
                helper.assertTrue(state.is(Blocks.NETHER_PORTAL), "Missing portal block at " + pos);
                helper.assertValueEqual(
                        state.getValue(NetherPortalBlock.AXIS),
                        Direction.Axis.X,
                        "Portal axis at " + pos);
            }
        }
        helper.succeed();
    }

    private static void loadSearchArea(ServerLevel level, BlockPos origin) {
        int minX = SectionPos.blockToSectionCoord(origin.getX() - SEARCH_FOOTPRINT);
        int maxX = SectionPos.blockToSectionCoord(origin.getX() + SEARCH_FOOTPRINT);
        int minZ = SectionPos.blockToSectionCoord(origin.getZ() - SEARCH_FOOTPRINT);
        int maxZ = SectionPos.blockToSectionCoord(origin.getZ() + SEARCH_FOOTPRINT);
        for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
            for (int chunkX = minX; chunkX <= maxX; chunkX++) {
                level.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, true);
            }
        }
    }

    private static void installPlatform(ServerLevel level, BlockPos origin) {
        var floor = Blocks.OBSIDIAN.defaultBlockState();
        for (int x = -PLATFORM_RADIUS; x <= PLATFORM_RADIUS; x++) {
            for (int z = -PLATFORM_RADIUS; z <= PLATFORM_RADIUS; z++) {
                level.setBlock(origin.offset(x, -1, z), floor, 3);
            }
        }
    }
}
