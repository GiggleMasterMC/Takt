package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.blockcontacts.PistonGround;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class PistonGroundGameTests {
    @GameTest
    public void horizontalPushKeepsTheSpeedFactor(GameTestHelper helper) {
        var cell = new BlockPos(1, 1, 1);
        helper.setBlock(cell.below(), Blocks.SOUL_SAND);
        var start = Vec3.atBottomCenterOf(helper.absolutePos(cell));
        var tnt = new PrimedTnt(helper.getLevel(), start.x, start.y, start.z, null);
        var push = new Vec3(0.25, 0, 0);
        tnt.setDeltaMovement(1, 0, 0);
        tnt.move(MoverType.PISTON, push);
        helper.assertTrue(PistonGround.canSkipLookup(tnt, MoverType.PISTON, push), "Free push");
        helper.assertValueEqual(tnt.position(), start.add(push), "Position after push");
        helper.assertValueEqual(
                tnt.getDeltaMovement().x,
                (double) Blocks.SOUL_SAND.getSpeedFactor(),
                "Speed factor");
        helper.assertFalse(
                PistonGround.canSkipLookup(tnt, MoverType.SELF, push), "Normal movement");
        helper.assertFalse(
                PistonGround.canSkipLookup(tnt, MoverType.PISTON, new Vec3(0, -0.25, 0)),
                "Vertical push");
        tnt.setOnGround(true);
        helper.assertFalse(
                PistonGround.canSkipLookup(tnt, MoverType.PISTON, push), "Ground contact");
        helper.succeed();
    }

    @GameTest
    public void blockedPushKeepsTheGroundLookup(GameTestHelper helper) {
        var cell = new BlockPos(1, 1, 1);
        helper.setBlock(cell.east(), Blocks.OBSIDIAN);
        var start = Vec3.atBottomCenterOf(helper.absolutePos(cell));
        var tnt = new PrimedTnt(helper.getLevel(), start.x, start.y, start.z, null);
        var push = new Vec3(0.25, 0, 0);
        tnt.move(MoverType.PISTON, push);
        helper.assertTrue(tnt.horizontalCollision, "TNT reached the wall");
        helper.assertFalse(PistonGround.canSkipLookup(tnt, MoverType.PISTON, push), "Wall contact");
        helper.succeed();
    }
}
