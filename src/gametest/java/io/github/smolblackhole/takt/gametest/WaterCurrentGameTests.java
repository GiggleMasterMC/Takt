package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.watercurrent.WaterCurrent;
import io.github.smolblackhole.takt.gametest.fixtures.TestEntities;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;

public final class WaterCurrentGameTests {
    @GameTest
    public void straightWaterMatchesTheOriginalFlow(GameTestHelper helper) {
        var cell = IceChannel.interiorCell(helper);
        var pos = helper.absolutePos(cell);
        var level = helper.getLevel();
        helper.setBlock(cell, Blocks.WATER);
        for (var side : Direction.Plane.HORIZONTAL) {
            helper.setBlock(cell.relative(side), Blocks.WATER);
        }
        var state = level.getFluidState(pos);
        try (var entities = new TestEntities(helper)) {
            var item = entities.dropNetherrack(cell);
            var fluids = new EntityFluidInteraction(Set.of(FluidTags.WATER));
            int before = GameTestPaths.straightCurrents;
            fluids.update(item, false);
            helper.assertTrue(fluids.isInFluid(FluidTags.WATER), "Item in source water");
            helper.assertValueEqual(
                    GameTestPaths.straightCurrents - before,
                    GameTestPaths.enabled("mixin.watercurrent") ? 1 : 0,
                    "Item current shortcut");
        }
        helper.assertValueEqual(
                WaterCurrent.straight(level, pos, state), state.getFlow(level, pos), "Still water");
        for (var side : Direction.Plane.HORIZONTAL) {
            var neighbour = cell.relative(side);
            helper.setBlock(
                    neighbour, Fluids.FLOWING_WATER.getFlowing(5, false).createLegacyBlock());
            helper.assertValueEqual(
                    WaterCurrent.straight(level, pos, state),
                    state.getFlow(level, pos),
                    "Flow toward " + side);
            helper.setBlock(neighbour, Blocks.WATER);
        }
        helper.setBlock(cell.west(), Blocks.GLASS);
        helper.setBlock(cell.east(), Blocks.GLASS);
        helper.setBlock(
                cell.north(), Fluids.FLOWING_WATER.getFlowing(4, false).createLegacyBlock());
        helper.assertValueEqual(
                WaterCurrent.straight(level, pos, state),
                state.getFlow(level, pos),
                "Glass channel");
        helper.setBlock(cell.west(), Blocks.WATER);
        helper.setBlock(cell.east(), Fluids.FLOWING_WATER.getFlowing(5, false).createLegacyBlock());
        helper.assertTrue(
                WaterCurrent.straight(level, pos, state) == null,
                "Diagonal flow uses the full calculation");
        helper.setBlock(cell.east(), Blocks.AIR);
        helper.assertTrue(
                WaterCurrent.straight(level, pos, state) == null,
                "An empty neighbour may have water below");
        helper.assertTrue(
                WaterCurrent.straight(level, pos, Fluids.FLOWING_WATER.getFlowing(5, true)) == null,
                "Falling water");
        helper.assertTrue(
                WaterCurrent.straight(level, pos.offset(-(pos.getX() & 15), 0, 0), state) == null,
                "Chunk boundary");
        var distant = pos.east(16384);
        var chunks = level.getChunkSource();
        int cx = distant.getX() >> 4;
        int cz = distant.getZ() >> 4;
        helper.assertTrue(chunks.getChunkNow(cx, cz) == null, "Missing distant chunk");
        helper.assertTrue(WaterCurrent.straight(level, distant, state) == null, "Unknown flow");
        helper.assertTrue(chunks.getChunkNow(cx, cz) == null, "Flow check did not load the chunk");
        helper.succeed();
    }
}
