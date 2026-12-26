package io.github.smolblackhole.takt.gametest.fixtures;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public record PistonFixture(Vec3 start, PrimedTnt tnt) {
    public static final Vec3 PUSH = new Vec3(0.25, 0, 0);

    public static PistonFixture at(GameTestHelper helper, BlockPos cell) {
        var start = Vec3.atBottomCenterOf(helper.absolutePos(cell));
        var tnt = new PrimedTnt(helper.getLevel(), start.x, start.y, start.z, null);
        tnt.setDeltaMovement(Vec3.ZERO);
        return new PistonFixture(start, tnt);
    }

    public void push() {
        tnt.move(MoverType.PISTON, PUSH);
    }

    public static void moveHalfBlock(
            GameTestHelper helper, BlockPos cell, BlockState moved, boolean extending) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(cell);
        var state =
                Blocks.MOVING_PISTON
                        .defaultBlockState()
                        .setValue(MovingPistonBlock.FACING, Direction.EAST);
        var piston =
                new PistonMovingBlockEntity(pos, state, moved, Direction.EAST, extending, false);
        level.setBlockAndUpdate(pos, state);
        level.setBlockEntity(piston);
        PistonMovingBlockEntity.tick(level, pos, state, piston);
    }
}
