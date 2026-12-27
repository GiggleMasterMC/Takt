package io.github.smolblackhole.takt.gametest.movement;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.PistonFixture;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.border.BorderStatus;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;

public final class PistonBorderTests {
    @GameTest
    public void movingPistonFollowsLiveBorder(GameTestHelper test)
            throws ReflectiveOperationException {
        var level = test.getLevel();
        var cell = new BlockPos(2, 2, 2);
        var piston =
                PistonFixture.placeMovingPiston(test, cell, Blocks.STONE.defaultBlockState(), true);
        var pos = piston.getBlockPos();
        test.setBlock(cell.south(), Blocks.FURNACE);
        var furnace = level.getBlockEntity(test.absolutePos(cell.south()));
        var order = new ArrayList<BlockPos>();
        var moving = bind(test, piston, order);
        var stationary = bind(test, furnace, order);
        var border = level.getWorldBorder();
        test.assertValueEqual(border.getStatus(), BorderStatus.STATIONARY, "Initial border");
        double x = border.getCenterX();
        double z = border.getCenterZ();
        double size = border.getSize();
        try {
            // Exercise the same bound tickers without advancing the shared test world
            border.setCenter(pos.getX() - 4, pos.getZ());
            border.setSize(4);
            int before = GameTestPaths.borderListeners;
            moving.tick();
            test.assertValueEqual(
                    GameTestPaths.borderListeners,
                    before,
                    "Moving piston checks the border directly");
            stationary.tick();
            int listeners = GameTestPaths.enabled("integration.lithium") ? 1 : 0;
            test.assertValueEqual(
                    GameTestPaths.borderListeners - before,
                    listeners,
                    "Furnace keeps Lithium's listener");
            test.assertTrue(order.isEmpty(), "Both tickers start outside");
            border.lerpSizeBetween(4, 16, 4, level.getGameTime());
            cross(test, border, moving, stationary, order);
            test.assertTrue(border.isWithinBounds(pos), "Border grew past the piston");
            border.lerpSizeBetween(16, 4, 4, level.getGameTime());
            cross(test, border, moving, stationary, order);
            test.assertFalse(border.isWithinBounds(pos), "Border shrank past the piston");
            border.setCenter(pos.getX(), pos.getZ());
            check(test, border, moving, stationary, order);
        } finally {
            border.setCenter(x, z);
            border.setSize(size);
        }
        test.succeed();
    }

    private static TickingBlockEntity bind(
            GameTestHelper test, BlockEntity entity, List<BlockPos> order)
            throws ReflectiveOperationException {
        var create =
                LevelChunk.class.getDeclaredMethod(
                        "createTicker", BlockEntity.class, BlockEntityTicker.class);
        create.setAccessible(true);
        var chunk = test.getLevel().getChunkAt(entity.getBlockPos());
        BlockEntityTicker<BlockEntity> record = (level, pos, state, blockEntity) -> order.add(pos);
        return (TickingBlockEntity) create.invoke(chunk, entity, record);
    }

    private static void cross(
            GameTestHelper test,
            WorldBorder border,
            TickingBlockEntity piston,
            TickingBlockEntity furnace,
            List<BlockPos> order) {
        for (int i = 0; i < 4; i++) {
            border.tick();
            check(test, border, piston, furnace, order);
        }
    }

    private static void check(
            GameTestHelper test,
            WorldBorder border,
            TickingBlockEntity piston,
            TickingBlockEntity furnace,
            List<BlockPos> order) {
        order.clear();
        var expected = new ArrayList<BlockPos>();
        for (var ticker : List.of(piston, furnace)) {
            if (border.isWithinBounds(ticker.getPos())) {
                expected.add(ticker.getPos());
            }
            ticker.tick();
        }
        test.assertValueEqual(order, expected, "Tick order at size " + border.getSize());
    }
}
