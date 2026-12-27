package io.github.smolblackhole.takt.gametest.fixtures;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.PistonType;
import net.minecraft.world.phys.Vec3;

public record PistonFixture(Vec3 start, PrimedTnt tnt) {
    public static final Vec3 PUSH = new Vec3(0.25, 0, 0);

    public static PistonFixture at(GameTestHelper helper, BlockPos cell) {
        var start = Vec3.atBottomCenterOf(helper.absolutePos(cell));
        return new PistonFixture(start, TestEntities.stationaryTnt(helper.getLevel(), start));
    }

    public void push() {
        tnt.move(MoverType.PISTON, PUSH);
    }

    public static PistonMovingBlockEntity placeMovingPiston(
            GameTestHelper helper, BlockPos cell, BlockState moved, boolean extending) {
        return placeMovingPiston(
                helper.getLevel(), helper.absolutePos(cell), moved, Direction.EAST, extending);
    }

    public static PistonMovingBlockEntity placeMovingPiston(
            ServerLevel level,
            BlockPos pos,
            BlockState moved,
            Direction facing,
            boolean extending) {
        var state =
                Blocks.MOVING_PISTON.defaultBlockState().setValue(MovingPistonBlock.FACING, facing);
        var piston = new PistonMovingBlockEntity(pos, state, moved, facing, extending, false);
        level.setBlockAndUpdate(pos, state);
        level.setBlockEntity(piston);
        return piston;
    }

    public static PistonMovingBlockEntity retractStickyPiston(
            GameTestHelper helper, BlockPos cell) {
        var base =
                Blocks.STICKY_PISTON
                        .defaultBlockState()
                        .setValue(PistonBaseBlock.FACING, Direction.EAST)
                        .setValue(PistonBaseBlock.EXTENDED, true);
        var head =
                Blocks.PISTON_HEAD
                        .defaultBlockState()
                        .setValue(PistonHeadBlock.FACING, Direction.EAST)
                        .setValue(PistonHeadBlock.TYPE, PistonType.STICKY);
        helper.setBlock(cell, base);
        helper.setBlock(cell.east(), head);
        var level = helper.getLevel();
        var pos = helper.absolutePos(cell);
        helper.assertTrue(
                base.triggerEvent(
                        level,
                        pos,
                        PistonBaseBlock.TRIGGER_CONTRACT,
                        Direction.EAST.get3DDataValue()),
                "Sticky piston retracts");
        return (PistonMovingBlockEntity) level.getBlockEntity(pos);
    }

    public static void advanceHalfBlock(GameTestHelper helper, PistonMovingBlockEntity piston) {
        PistonMovingBlockEntity.tick(
                helper.getLevel(), piston.getBlockPos(), piston.getBlockState(), piston);
    }
}
