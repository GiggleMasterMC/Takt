package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.watercurrent.WaterCurrent;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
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
        helper.succeed();
    }
}
