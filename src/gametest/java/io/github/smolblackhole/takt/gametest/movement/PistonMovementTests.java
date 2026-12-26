package io.github.smolblackhole.takt.gametest.movement;

import io.github.smolblackhole.takt.features.pistonmovement.PistonMovement;
import io.github.smolblackhole.takt.gametest.fixtures.PistonFixture;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class PistonMovementTests {
    @GameTest
    public void pistonHeadPushesEachTargetByItsOwnOverlap(GameTestHelper helper) {
        var head =
                Blocks.PISTON_HEAD
                        .defaultBlockState()
                        .setValue(PistonHeadBlock.FACING, Direction.EAST);
        checkPush(helper, head, true, 0);
    }

    @GameTest
    public void slimeLaunchesBothTargets(GameTestHelper helper) {
        checkPush(helper, Blocks.SLIME_BLOCK.defaultBlockState(), true, 1);
    }

    @GameTest
    public void retractingHoneyPushesBothTargetsWest(GameTestHelper helper) {
        checkPush(helper, Blocks.HONEY_BLOCK.defaultBlockState(), false, 0);
    }

    private static void checkPush(
            GameTestHelper helper, BlockState moved, boolean extending, double speed) {
        var cell = new BlockPos(2, 1, 2);
        var near = PistonFixture.at(helper, cell).tnt();
        var far = PistonFixture.at(helper, cell).tnt();
        far.setPos(far.position().add(extending ? 0.25 : -0.25, 0, 0));
        var level = helper.getLevel();
        try {
            helper.assertTrue(
                    level.addFreshEntity(near) && level.addFreshEntity(far), "Spawn both targets");
            PistonFixture.moveHalfBlock(helper, cell, moved, extending);
            var pos = helper.absolutePos(cell);
            var shape = moved.getCollisionShape(level, pos).bounds();
            double edge =
                    pos.getX() + (extending ? shape.maxX - 0.5 + 0.01 : shape.minX + 0.5 - 0.01);
            for (var tnt : List.of(near, far)) {
                var box = tnt.getBoundingBox();
                double face = extending ? box.minX : box.maxX;
                helper.assertTrue(
                        Math.abs(face - edge) < 1.0E-6, "Expected face " + edge + ", got " + face);
                helper.assertValueEqual(tnt.getDeltaMovement().x, speed, "Horizontal velocity");
            }
        } finally {
            near.discard();
            far.discard();
        }
        helper.succeed();
    }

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
    public void tntLeavingTheSectionMakesRoomForABoat(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var level = helper.getLevel();
        var source = PistonFixture.at(helper, cell).tnt();
        var other = PistonFixture.at(helper, cell).tnt();
        var box = source.getBoundingBox();
        try {
            helper.assertTrue(
                    level.addFreshEntity(source) && level.addFreshEntity(other), "Spawn TNT pair");
            helper.assertTrue(
                    level.getEntityCollisions(source, box).isEmpty(), "TNT passes through TNT");
            helper.assertTrue(
                    level.getEntities(source, box).contains(other),
                    "Ordinary queries still find TNT");
            other.setPos(other.position().add(0, 16, 0));
            var boat = helper.spawn(EntityTypes.OAK_BOAT, cell);
            try {
                helper.assertValueEqual(
                        level.getEntityCollisions(source, box).size(),
                        1,
                        "Boat replaces the second TNT");
                boat.setPos(other.position());
                helper.assertTrue(
                        level.getEntityCollisions(source, box).isEmpty(), "Boat left the section");
                helper.assertValueEqual(
                        level.getEntityCollisions(source, other.getBoundingBox()).size(),
                        1,
                        "Boat in the next section");
            } finally {
                boat.discard();
            }
        } finally {
            source.discard();
            other.discard();
        }
        helper.succeed();
    }

    @GameTest
    public void mixedTntSectionTracksBoatsInSectionOrder(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var level = helper.getLevel();
        var stack = new ArrayList<PrimedTnt>();
        var drop = helper.spawnItem(Items.NETHERRACK, Vec3.atBottomCenterOf(cell));
        var first = helper.spawn(EntityTypes.OAK_BOAT, cell);
        var second = helper.spawn(EntityTypes.OAK_BOAT, cell);
        try {
            for (int i = 0; i < 8; i++) {
                var tnt = PistonFixture.at(helper, cell).tnt();
                helper.assertTrue(level.addFreshEntity(tnt), "Spawn TNT stack");
                stack.add(tnt);
            }
            var source = stack.getFirst();
            var pos = source.position();
            var away = pos.add(0, 16, 0);
            var box = source.getBoundingBox();
            first.setPos(away);
            second.setPos(away);
            helper.assertTrue(
                    level.getEntityCollisions(source, box).isEmpty(),
                    "Only a dropped item among the TNT");
            second.setPos(pos);
            first.setPos(pos.add(0.125, 0, 0));
            var shapes = level.getEntityCollisions(source, box);
            helper.assertValueEqual(shapes.size(), 2, "Both boats entered");
            helper.assertValueEqual(
                    shapes.getFirst().bounds(), second.getBoundingBox(), "First arrival");
            helper.assertValueEqual(
                    shapes.getLast().bounds(), first.getBoundingBox(), "Second arrival");
            second.setPos(away);
            first.setPos(pos);
            var remaining = level.getEntityCollisions(source, box);
            helper.assertValueEqual(remaining.size(), 1, "One boat left");
            helper.assertValueEqual(
                    remaining.getFirst().bounds(),
                    first.getBoundingBox(),
                    "Use the current boat position");
            for (int i = 1; i < stack.size(); i++) {
                stack.get(i).setPos(away);
            }
            helper.assertValueEqual(
                    level.getEntityCollisions(source, box).size(),
                    1,
                    "Boat still blocks after TNT leaves");
        } finally {
            stack.forEach(Entity::discard);
            first.discard();
            second.discard();
            drop.discard();
        }
        helper.succeed();
    }

    @GameTest
    public void tntIgnoresReturningDropsButStopsForSolidItems(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var source = PistonFixture.at(helper, cell).tnt();
        var level = helper.getLevel();
        var box = source.getBoundingBox();
        var drop = helper.spawnItem(Items.NETHERRACK, Vec3.atBottomCenterOf(cell));
        var solid =
                new ItemEntity(
                        level,
                        source.getX(),
                        source.getY(),
                        source.getZ(),
                        Items.STONE.getDefaultInstance()) {
                    @Override
                    public boolean canBeCollidedWith(Entity other) {
                        return true;
                    }
                };
        try {
            helper.assertTrue(level.addFreshEntity(source), "Spawn TNT");
            helper.assertTrue(level.getEntityCollisions(source, box).isEmpty(), "Ordinary drop");
            drop.setPos(source.position().add(0, 16, 0));
            helper.assertTrue(
                    level.getEntityCollisions(source, box).isEmpty(), "Drop left the section");
            drop.setPos(source.position());
            helper.assertTrue(
                    level.getEntities(source, box).contains(drop),
                    "Ordinary lookup finds the returning drop");
            helper.assertTrue(level.addFreshEntity(solid), "Spawn a solid item subclass");
            var hits = level.getEntityCollisions(source, box);
            helper.assertValueEqual(hits.size(), 1, "Only the solid item blocks TNT");
            helper.assertValueEqual(
                    hits.getFirst().bounds(), solid.getBoundingBox(), "Solid item bounds");
            solid.discard();
            helper.assertTrue(
                    level.getEntityCollisions(source, box).isEmpty(), "Solid item removed");
        } finally {
            source.discard();
            solid.discard();
            drop.discard();
        }
        helper.succeed();
    }

    @GameTest
    public void solidTntSubclassStillBlocksTnt(GameTestHelper helper) {
        var source = PistonFixture.at(helper, new BlockPos(2, 1, 2)).tnt();
        var level = helper.getLevel();
        var solid =
                new PrimedTnt(level, source.getX(), source.getY(), source.getZ(), null) {
                    @Override
                    public boolean canBeCollidedWith(Entity other) {
                        return true;
                    }
                };
        try {
            helper.assertTrue(level.addFreshEntity(solid), "Spawn solid TNT");
            helper.assertValueEqual(
                    level.getEntityCollisions(source, source.getBoundingBox()).size(),
                    1,
                    "Solid TNT subclass");
        } finally {
            solid.discard();
        }
        helper.succeed();
    }

    @GameTest
    public void boatStopsTntBeforeTheWall(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        helper.setBlock(cell.north(), Blocks.OBSIDIAN);
        var tnt = PistonFixture.at(helper, cell).tnt();
        tnt.setPos(tnt.position().add(0, 0, 0.2));
        var boat = helper.spawn(EntityTypes.OAK_BOAT, cell);
        try {
            double face = tnt.getBoundingBox().minZ - 0.125;
            boat.setPos(tnt.getX(), tnt.getY(), face - boat.getBbWidth() * 0.5);
            tnt.move(MoverType.PISTON, new Vec3(0, 0, -0.5));
            helper.assertTrue(tnt.horizontalCollision, "Northward push hit the boat");
            helper.assertTrue(
                    Math.abs(tnt.getBoundingBox().minZ - face) < 1e-6,
                    "TNT must stop at the boat before the block");
        } finally {
            boat.discard();
        }
        helper.succeed();
    }

    @GameTest
    public void pushAcrossTwoBlocksStopsAtTheNearerFace(GameTestHelper helper) {
        var cell = new BlockPos(1, 1, 1);
        helper.setBlock(cell.east(), Blocks.HONEY_BLOCK);
        helper.setBlock(cell.east().south(), Blocks.OBSIDIAN);
        var fixture = PistonFixture.at(helper, cell);
        var tnt = fixture.tnt();
        tnt.setPos(tnt.position().add(0, 0, 0.5));
        fixture.push();
        double face = helper.absolutePos(cell.east()).getX();
        helper.assertTrue(
                Math.abs(tnt.getBoundingBox().maxX - face) < 1e-6,
                "Obsidian extends past the inset honey face");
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
