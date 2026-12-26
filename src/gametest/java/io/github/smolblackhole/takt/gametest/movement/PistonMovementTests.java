package io.github.smolblackhole.takt.gametest.movement;

import io.github.smolblackhole.takt.features.pistonmovement.PistonMovement;
import io.github.smolblackhole.takt.gametest.fixtures.PistonFixture;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class PistonMovementTests {
    @GameTest
    public void horizontalPushKeepsTheSpeedFactor(GameTestHelper helper) {
        var cell = new BlockPos(1, 1, 1);
        helper.setBlock(cell.below(), Blocks.SOUL_SAND);
        var fixture = PistonFixture.at(helper, cell);
        var tnt = fixture.tnt();
        var push = PistonFixture.PUSH;
        tnt.setDeltaMovement(1, 0, 0);
        fixture.push();
        helper.assertTrue(
                PistonMovement.canSkipGroundRead(tnt, MoverType.PISTON, push), "Free push");
        helper.assertValueEqual(tnt.position(), fixture.start().add(push), "Position after push");
        helper.assertValueEqual(
                tnt.getDeltaMovement().x,
                (double) Blocks.SOUL_SAND.getSpeedFactor(),
                "Speed factor");
        helper.assertFalse(
                PistonMovement.canSkipGroundRead(tnt, MoverType.SELF, push), "Normal movement");
        helper.assertFalse(
                PistonMovement.canSkipGroundRead(tnt, MoverType.PISTON, new Vec3(0, -0.25, 0)),
                "Vertical push");
        tnt.setOnGround(true);
        helper.assertFalse(
                PistonMovement.canSkipGroundRead(tnt, MoverType.PISTON, push), "Ground contact");
        helper.succeed();
    }

    @GameTest
    public void blockedPushKeepsTheGroundLookup(GameTestHelper helper) {
        var cell = new BlockPos(1, 1, 1);
        helper.setBlock(cell.east(), Blocks.OBSIDIAN);
        var fixture = PistonFixture.at(helper, cell);
        var tnt = fixture.tnt();
        var push = PistonFixture.PUSH;
        fixture.push();
        helper.assertTrue(tnt.horizontalCollision, "TNT reached the wall");
        helper.assertFalse(
                PistonMovement.canSkipGroundRead(tnt, MoverType.PISTON, push), "Wall contact");
        helper.succeed();
    }
}
