package io.github.smolblackhole.takt.gametest.movement;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.PistonFixture;
import io.github.smolblackhole.takt.gametest.fixtures.TestEntities;
import java.util.ArrayList;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.Vec3;

public final class PistonSweepTests {
    @GameTest
    public void gateMovesStackAboveItWithoutGravity(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var base = new BlockPos(4, 2, 2);
        var power = base.east();
        helper.setBlock(
                base,
                Blocks.STICKY_PISTON
                        .defaultBlockState()
                        .setValue(PistonBaseBlock.FACING, Direction.WEST));
        helper.setBlock(base.west(), Blocks.SLIME_BLOCK);
        helper.setBlock(
                base.west().above(),
                Blocks.OAK_FENCE_GATE
                        .defaultBlockState()
                        .setValue(FenceGateBlock.FACING, Direction.NORTH));
        var start = Vec3.atLowerCornerOf(helper.absolutePos(base.west(2).above(2))).add(0.5, 0, 0);
        var entities = new TestEntities(helper);
        var targets = stack(entities, cell, start);
        var missed = entities.spawnTnt(cell);
        missed.setNoGravity(true);
        var outside = start.add(0, 0, -0.13);
        missed.setPos(outside);
        helper.setBlock(power, Blocks.REDSTONE_BLOCK);
        helper.startSequence()
                .thenIdle(4)
                .thenExecute(
                        () -> {
                            for (var tnt : targets) {
                                helper.assertTrue(
                                        tnt.position().distanceTo(start.add(-1, 0, 0)) < 1e-6,
                                        "First stroke clears the stack");
                            }
                            helper.setBlock(power, Blocks.AIR);
                        })
                .thenIdle(4)
                .thenExecute(
                        () -> {
                            helper.assertTrue(
                                    helper.getBlockState(base.west().above())
                                            .is(Blocks.OAK_FENCE_GATE),
                                    "Gate retracts");
                            helper.setBlock(power, Blocks.REDSTONE_BLOCK);
                        })
                .thenIdle(4)
                .thenExecute(
                        () -> {
                            try (entities) {
                                helper.assertTrue(
                                        helper.getBlockState(base.west(2).above())
                                                .is(Blocks.OAK_FENCE_GATE),
                                        "Gate extends with the slime block");
                                for (var tnt : targets) {
                                    helper.assertTrue(
                                            tnt.position().distanceTo(start.add(-1, 0, 0)) < 1e-6,
                                            "Second stroke leaves the stack in place");
                                }
                                helper.assertValueEqual(
                                        missed.position(),
                                        outside,
                                        "TNT north of the gate stays still");
                            }
                        })
                .thenSucceed();
    }

    private static ArrayList<PrimedTnt> stack(TestEntities entities, BlockPos cell, Vec3 start) {
        var stack = new ArrayList<PrimedTnt>(8);
        for (int i = 0; i < 8; ++i) {
            var tnt = entities.spawnTnt(cell);
            tnt.setNoGravity(true);
            tnt.setPos(start);
            stack.add(tnt);
        }
        return stack;
    }

    @GameTest
    public void recheckFenceBelowStackAfterDropMoves(GameTestHelper helper) {
        var level = helper.getLevel();
        var cell = new BlockPos(2, 1, 2);
        var origin = helper.absolutePos(cell);
        var pos =
                new BlockPos(
                        (origin.getX() & ~15) + 8,
                        (level.getMaxY() & ~15) - 16,
                        (origin.getZ() & ~15) + 8);
        var fence = pos.east().below();
        var start = Vec3.atLowerCornerOf(pos).add(0.49, 0.125, 0.5);
        helper.assertTrue(
                level.isEmptyBlock(pos) && level.isEmptyBlock(fence), "Space for piston and fence");
        try (var entities = new TestEntities(helper)) {
            var piston =
                    PistonFixture.placeMovingPiston(
                            level, pos, Blocks.STONE.defaultBlockState(), Direction.EAST, true);
            var free = stack(entities, cell, start);
            entities.spawn(
                    new ItemEntity(
                            level, start.x, start.y, start.z, Items.STONE.getDefaultInstance()) {
                        @Override
                        public void move(MoverType type, Vec3 delta) {
                            super.move(type, delta);
                            if (type == MoverType.PISTON)
                                level.setBlockAndUpdate(
                                        fence, Blocks.OAK_FENCE.defaultBlockState());
                        }
                    });
            var blocked = stack(entities, cell, start);
            int before = GameTestPaths.trimmedSweeps;
            PistonFixture.advanceHalfBlock(helper, piston);
            for (var tnt : free) {
                helper.assertTrue(
                        Math.abs(tnt.getX() - start.x - 0.51) < 1e-6,
                        "Free push before fence placement");
            }
            helper.assertTrue(
                    level.getBlockState(fence).is(Blocks.OAK_FENCE), "Drop hook placed fence");
            for (var tnt : blocked) {
                helper.assertTrue(
                        Math.abs(tnt.getBoundingBox().maxX - pos.getX() - 1.375) < 1e-6,
                        "Fence below stops the remaining stack");
            }
            if (GameTestPaths.enabled("mixin.pistonmovement")) {
                helper.assertTrue(
                        GameTestPaths.trimmedSweeps - before >= 12,
                        "Share sweeps before and after the edit");
            }
        } finally {
            level.removeBlock(pos, false);
            level.removeBlock(fence, false);
        }
        helper.succeed();
    }
}
