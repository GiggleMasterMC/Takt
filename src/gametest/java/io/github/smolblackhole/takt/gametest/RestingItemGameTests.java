package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.blockcontacts.RestingItemBlocks;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.phys.Vec3;

public final class RestingItemGameTests {
    @GameTest(maxTicks = 400)
    public void placingABlockInvalidatesTheRestingDropCheck(GameTestHelper helper) {
        var cell = clearCell(helper);
        var drop = restOnFloor(helper, cell);
        var level = helper.getLevel();
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(drop.onGround(), "Item settled on the floor"))
                .thenExecute(
                        () -> {
                            var box = drop.getBoundingBox().deflate(1.0E-7);
                            helper.assertTrue(
                                    RestingItemBlocks.airSection(drop, box) != null,
                                    "The resting drop qualifies for the section check");
                            helper.assertTrue(level.noCollision(drop, box), "Drop starts in air");
                            helper.assertTrue(
                                    !RestingItemBlocks.isClear(drop, box.move(1, 0, 0)),
                                    "Different query must use the normal sweep");
                            helper.setBlock(cell.below(), Blocks.OAK_FENCE);
                            helper.assertTrue(
                                    !level.noCollision(drop, box),
                                    "Fence extends into the air cell");
                            helper.setBlock(cell.below(), Blocks.STONE);
                            helper.assertTrue(
                                    level.noCollision(drop, box),
                                    "Replacing the fence clears the cell");
                            helper.setBlock(cell, Blocks.STONE);
                            helper.assertTrue(
                                    !level.noCollision(drop, box),
                                    "Block placement invalidated the check");
                        })
                .thenSucceed();
    }

    @GameTest
    public void sectionEdgesKeepTheAdjacentSweep(GameTestHelper helper) {
        var level = helper.getLevel();
        var drop = restOnFloor(helper, clearCell(helper));
        var origin = helper.absolutePos(BlockPos.ZERO);
        var corner =
                new BlockPos(origin.getX() & ~15, (origin.getY() & ~15) + 16, origin.getZ() & ~15);
        var center = corner.offset(8, 8, 8);
        for (var side : Direction.values()) {
            var cell =
                    center.relative(
                            side,
                            side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 7 : 8);
            var adjacent = cell.relative(side);
            var original = level.getBlockState(adjacent);
            drop.setPos(Vec3.atBottomCenterOf(cell));
            drop.setOnGround(true);
            var box = drop.getBoundingBox().deflate(1.0E-7);
            helper.assertTrue(
                    RestingItemBlocks.airSection(drop, box) == null, "Section boundary " + side);
            try {
                level.setBlockAndUpdate(adjacent, Blocks.STONE.defaultBlockState());
                helper.assertTrue(
                        level.noCollision(drop, box), "Adjacent full block stays outside " + side);
                if (side == Direction.DOWN) {
                    level.setBlockAndUpdate(adjacent, Blocks.OAK_FENCE.defaultBlockState());
                    helper.assertTrue(
                            !level.noCollision(drop, box),
                            "Fence reaches across the section boundary");
                }
                level.setBlockAndUpdate(adjacent, Blocks.AIR.defaultBlockState());
                helper.assertTrue(level.noCollision(drop, box), "Empty neighbour " + side);
            } finally {
                level.setBlockAndUpdate(adjacent, original);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void movingPistonChangesShapeWithoutReplacingTheBlock(GameTestHelper helper) {
        var cell = clearCell(helper);
        var drop = restOnFloor(helper, cell);
        var level = helper.getLevel();
        var pos = helper.absolutePos(cell.east());
        var state =
                Blocks.MOVING_PISTON
                        .defaultBlockState()
                        .setValue(MovingPistonBlock.FACING, Direction.EAST);
        var piston =
                new PistonMovingBlockEntity(
                        pos, state, Blocks.STONE.defaultBlockState(), Direction.EAST, true, false);
        var box = drop.getBoundingBox().deflate(1.0E-7);
        helper.assertTrue(level.noCollision(drop, box), "The cell starts clear");
        level.setBlockAndUpdate(pos, state);
        level.setBlockEntity(piston);
        helper.assertTrue(!RestingItemBlocks.isClear(drop, box), "Moving shapes require a sweep");
        helper.assertTrue(
                !level.noCollision(drop, box), "The moving stone occupies the drop's cell");
        PistonMovingBlockEntity.tick(level, pos, state, piston);
        PistonMovingBlockEntity.tick(level, pos, state, piston);
        helper.assertTrue(
                level.getBlockState(pos).is(Blocks.MOVING_PISTON), "The piston is still moving");
        helper.assertTrue(level.noCollision(drop, box), "The stone moved out of the original box");
        helper.succeed();
    }

    @GameTest
    public void movingBoatStillCollidesWithAStationaryDrop(GameTestHelper helper) {
        var cell = clearCell(helper);
        var drop = restOnFloor(helper, cell);
        var level = helper.getLevel();
        var box = drop.getBoundingBox().deflate(1.0E-7);
        var boat = helper.spawn(EntityTypes.OAK_BOAT, Vec3.atBottomCenterOf(cell).add(2, 0, 0));
        var start = boat.position();
        helper.assertTrue(
                RestingItemBlocks.airSection(drop, box) != null,
                "The drop qualifies for the shortcut");
        helper.assertTrue(level.noCollision(drop, box), "Boat starts outside the drop");
        boat.setPos(drop.position());
        helper.assertTrue(level.noBlockCollision(drop, box), "The block sweep stays clear");
        helper.assertTrue(!level.noCollision(drop, box), "The boat overlaps the drop");
        boat.setPos(start);
        helper.assertTrue(level.noCollision(drop, box), "The boat left the drop");
        helper.succeed();
    }

    private static BlockPos clearCell(GameTestHelper helper) {
        var origin = helper.absolutePos(BlockPos.ZERO);
        // Keep the entire sweep inside a section even when the test starts on a chunk border
        return new BlockPos(localCell(origin.getX()), 1, localCell(origin.getZ()));
    }

    private static ItemEntity restOnFloor(GameTestHelper helper, BlockPos cell) {
        helper.setBlock(cell.below(), Blocks.STONE);
        helper.setBlock(cell, Blocks.AIR);
        var drop = IceChannel.dropNetherrack(helper, Vec3.atBottomCenterOf(cell), 1);
        drop.setOnGround(true);
        return drop;
    }

    private static int localCell(int origin) {
        int local = (origin + 2) & 15;
        if (local == 0) {
            return 3;
        }
        return local == 15 ? 1 : 2;
    }
}
