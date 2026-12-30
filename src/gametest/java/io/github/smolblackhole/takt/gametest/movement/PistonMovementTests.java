package io.github.smolblackhole.takt.gametest.movement;

import io.github.smolblackhole.takt.features.pistonmovement.PistonMovement;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.TestRoster;
import io.github.smolblackhole.takt.gametest.fixtures.PistonFixture;
import io.github.smolblackhole.takt.gametest.fixtures.TestEntities;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;

public final class PistonMovementTests {
    private static final BlockState EAST_HEAD =
            Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, Direction.EAST);

    @GameTest
    public void pistonHeadPushesEachTargetByItsOwnOverlap(GameTestHelper helper) {
        checkPush(helper, EAST_HEAD, true, 0);
    }

    @GameTest
    public void secondHalfStepFindsDropAcrossSectionCorner(GameTestHelper helper) {
        var level = helper.getLevel();
        var cell = new BlockPos(2, 1, 2);
        var origin = helper.absolutePos(cell);
        int y = SectionPos.sectionToBlockCoord(SectionPos.blockToSectionCoord(level.getMaxY()) - 1);
        int z = SectionPos.sectionToBlockCoord(SectionPos.blockToSectionCoord(origin.getZ() + 8));
        var pos = new BlockPos(origin.getX(), y, z);
        var previous = level.getBlockState(pos);
        helper.assertTrue(previous.isAir(), "Free space at the section corner");
        try (var entities = new TestEntities(helper)) {
            var piston =
                    PistonFixture.placeMovingPiston(level, pos, EAST_HEAD, Direction.EAST, true);
            PistonFixture.advanceHalfBlock(helper, piston);

            // Both drops start below and north of the plate. Only one reaches into its sweep
            var inside = entities.dropNetherrack(cell);
            var outside = entities.dropNetherrack(cell);
            inside.setPos(pos.getX() + 0.75, y - 0.05, z - 0.05);
            outside.setPos(pos.getX() + 0.75, y - 0.05, z - 0.25);
            var before = outside.position();
            PistonFixture.advanceHalfBlock(helper, piston);

            helper.assertTrue(
                    Math.abs(inside.getBoundingBox().minX - (pos.getX() + 1.01)) < 1e-6,
                    "Push the drop reaching across both section boundaries");
            helper.assertValueEqual(
                    outside.position(), before, "Leave the neighboring drop in place");
        } finally {
            level.setBlockAndUpdate(pos, previous);
        }
        helper.succeed();
    }

    @GameTest
    public void secondHalfStepMovesMixedStackIntoNextChunk(GameTestHelper helper)
            throws IOException {
        var level = helper.getLevel();
        var cell = new BlockPos(2, 1, 2);
        var origin = helper.absolutePos(cell);
        int x = SectionPos.sectionToBlockCoord(SectionPos.blockToSectionCoord(origin.getX() + 8));
        int y = SectionPos.sectionToBlockCoord(SectionPos.blockToSectionCoord(level.getMaxY()) - 1);
        var pos = new BlockPos(x - 1, y, origin.getZ());
        var previous = level.getBlockState(pos);
        helper.assertTrue(previous.isAir(), "Free space at the chunk edge");
        var cow = helper.spawn(EntityTypes.COW, cell);
        try (var entities = new TestEntities(helper);
                var roster = new TestRoster(helper)) {
            var piston =
                    PistonFixture.placeMovingPiston(level, pos, EAST_HEAD, Direction.EAST, true);
            PistonFixture.advanceHalfBlock(helper, piston);

            var targets = new ArrayList<Entity>();
            targets.add(roster.connect(0));
            targets.add(cow);
            targets.add(entities.dropNetherrack(cell));
            for (int i = 0; i < 64; i++) {
                targets.add(entities.spawnTnt(cell));
            }
            for (var target : targets) {
                target.setPos(x - 0.005, y - 0.05, pos.getZ() + 0.5);
            }
            int before = GameTestPaths.trimmedSweeps;
            PistonFixture.advanceHalfBlock(helper, piston);
            helper.assertValueEqual(
                    GameTestPaths.trimmedSweeps, before, "Use the full sweep across chunks");
            for (var target : targets) {
                helper.assertTrue(
                        Math.abs(target.getBoundingBox().minX - (x + 0.01)) < 1e-6,
                        "Piston must clear the chunk edge for "
                                + target.getType()
                                + " at "
                                + target.getX());
            }
        } finally {
            cow.discard();
            level.setBlockAndUpdate(pos, previous);
        }
        helper.succeed();
    }

    @GameTest
    public void rodPushesOnlyItemsInsideItsSweep(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var origin = Vec3.atLowerCornerOf(helper.absolutePos(cell));
        try (var entities = new TestEntities(helper)) {
            // Both drops are behind the plate. Only the center drop overlaps the rod
            var center = entities.dropNetherrack(cell);
            var side = entities.dropNetherrack(cell);
            center.setPos(origin.add(-0.16, 0.4, 0.5));
            side.setPos(origin.add(-0.16, 0.4, 0.18));
            var before = center.position();
            var beside = side.position();
            var piston = PistonFixture.placeMovingPiston(helper, cell, EAST_HEAD, true);
            PistonFixture.advanceHalfBlock(helper, piston);
            helper.assertTrue(
                    center.position().distanceTo(before.add(0.51, 0, 0)) < 1e-6,
                    "Rod pushes the center drop by a full step plus clearance");
            helper.assertValueEqual(
                    side.position(), beside, "The outer search box cannot push a drop");
        }
        helper.succeed();
    }

    @GameTest
    public void recheckHeadPositionAfterFirstPush(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var pos = helper.absolutePos(cell);
        var piston = PistonFixture.placeMovingPiston(helper, cell, EAST_HEAD, true);
        var visited = new ArrayList<ItemEntity>();
        var pushed = new ArrayList<ItemEntity>();
        class FinishingDrop extends ItemEntity {
            FinishingDrop(double z) {
                super(
                        helper.getLevel(),
                        pos.getX() + 0.25,
                        pos.getY() + 0.1,
                        pos.getZ() + z,
                        Items.STONE.getDefaultInstance());
            }

            @Override
            public PushReaction getPistonPushReaction() {
                visited.add(this);
                return super.getPistonPushReaction();
            }

            @Override
            public void move(MoverType type, Vec3 delta) {
                super.move(type, delta);
                if (type == MoverType.PISTON) {
                    pushed.add(this);
                    piston.finalTick();
                }
            }
        }
        try (var entities = new TestEntities(helper)) {
            var first = entities.spawn(new FinishingDrop(0.25));
            var second = entities.spawn(new FinishingDrop(0.75));
            PistonFixture.advanceHalfBlock(helper, piston);
            helper.assertTrue(
                    visited.equals(List.of(first, second)), "Both drops checked in order");
            helper.assertTrue(
                    pushed.equals(List.of(first)), "The plate has moved past the second drop");
        }
        helper.succeed();
    }

    @GameTest
    public void stickyHeadOnlyCorrectsDropsInsideTheBase(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var piston = PistonFixture.retractStickyPiston(helper, cell);
        var pos = helper.absolutePos(cell);
        class Drop extends ItemEntity {
            final List<Double> contactEdges = new ArrayList<>();

            Drop(double x) {
                super(
                        helper.getLevel(),
                        pos.getX() + x,
                        pos.getY() + 0.1,
                        pos.getZ() + 0.2,
                        Items.STONE.getDefaultInstance());
            }

            @Override
            public void applyEffectsFromBlocks(Vec3 from, Vec3 to) {
                contactEdges.add(getBoundingBox().minX - pos.getX());
                super.applyEffectsFromBlocks(from, to);
            }

            void checkEdges(double... expected) {
                helper.assertValueEqual(contactEdges.size(), expected.length, "Block effect count");
                for (int i = 0; i < expected.length; i++) {
                    helper.assertTrue(
                            Math.abs(contactEdges.get(i) - expected[i]) < 1e-6,
                            "Expected west edge "
                                    + expected[i]
                                    + " at contact "
                                    + i
                                    + ", got "
                                    + contactEdges);
                }
            }
        }

        try (var entities = new TestEntities(helper)) {
            var inside = entities.spawn(new Drop(1.25));
            var clear = entities.spawn(new Drop(1.75));
            PistonFixture.advanceHalfBlock(helper, piston);
            inside.checkEdges(0.99, 1.02);
            clear.checkEdges(1.115);
        }

        // A fresh drop has the full piston movement allowance for the second half step
        try (var entities = new TestEntities(helper)) {
            var clipped = entities.spawn(new Drop(1.25));
            PistonFixture.advanceHalfBlock(helper, piston);
            clipped.checkEdges(0.75, 1.02);
        }
        helper.succeed();
    }

    @GameTest
    public void pulledStoneDoesNotPushTheDropBackOut(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        helper.setBlock(cell.east(2), Blocks.STONE);
        var piston = PistonFixture.retractStickyPiston(helper, cell);
        var pos = helper.absolutePos(cell);
        var stone = (PistonMovingBlockEntity) helper.getLevel().getBlockEntity(pos.east());
        helper.assertTrue(
                stone != null && stone.getMovedState().is(Blocks.STONE),
                "Sticky piston pulls stone");
        PistonFixture.advanceHalfBlock(helper, piston);

        try (var entities = new TestEntities(helper)) {
            var drop = entities.dropNetherrack(cell);
            drop.setPos(pos.getX() + 1.75, pos.getY() + 0.1, pos.getZ() + 0.2);
            PistonFixture.advanceHalfBlock(helper, stone);
            helper.assertTrue(
                    Math.abs(drop.getBoundingBox().maxX - (pos.getX() + 1.49)) < 1e-6,
                    "Drop stays just west of the pulled block");
        }
        helper.succeed();
    }

    @GameTest
    public void slimeLaunchesBothTargets(GameTestHelper helper) {
        checkPush(helper, Blocks.SLIME_BLOCK.defaultBlockState(), true, 1);
    }

    @GameTest
    public void slimeAcceleratesBeforeCheckingTheSweptFace(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var origin = Vec3.atLowerCornerOf(helper.absolutePos(cell));
        var piston =
                PistonFixture.placeMovingPiston(
                        helper, cell, Blocks.SLIME_BLOCK.defaultBlockState(), true);
        try (var entities = new TestEntities(helper)) {
            var behind = entities.dropNetherrack(cell);
            var ahead = entities.dropNetherrack(cell);
            behind.setPos(origin.add(-0.5, 0.1, 0.5));
            ahead.setPos(origin.add(0.25, 0.1, 0.5));
            var start = behind.position();
            var velocity = new Vec3(-0.5, 0.25, -0.125);
            behind.setDeltaMovement(velocity);
            ahead.setDeltaMovement(velocity);
            PistonFixture.advanceHalfBlock(helper, piston);

            var launch = new Vec3(1, velocity.y, velocity.z);
            helper.assertValueEqual(
                    behind.getDeltaMovement(), launch, "Slime accelerates the rear drop");
            helper.assertValueEqual(behind.position(), start, "Only the front drop moves");
            helper.assertValueEqual(
                    ahead.getDeltaMovement(), launch, "Keep both transverse components");
            helper.assertTrue(
                    Math.abs(ahead.getBoundingBox().minX - (origin.x + 0.51)) < 1e-6,
                    "Front drop clears the moving face");
        }
        helper.succeed();
    }

    @GameTest
    public void slimePushStopsAtTheSolidDropBeforeTheWall(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var origin = Vec3.atLowerCornerOf(helper.absolutePos(cell));
        helper.setBlock(cell.east(), Blocks.OBSIDIAN);
        var piston =
                PistonFixture.placeMovingPiston(
                        helper, cell, Blocks.SLIME_BLOCK.defaultBlockState(), true);
        PistonFixture.advanceHalfBlock(helper, piston);
        try (var entities = new TestEntities(helper)) {
            var blocked = entities.dropNetherrack(cell);
            var wall = entities.dropNetherrack(cell);
            var other = entities.dropNetherrack(cell);
            blocked.setPos(origin.add(0.75, 0.1, 0.25));
            wall.setPos(origin.add(0.75, 0.1, 0.75));
            other.setPos(wall.position());
            var solid =
                    entities.spawn(
                            new ItemEntity(
                                    helper.getLevel(),
                                    origin.x + 1.0625,
                                    origin.y + 0.1,
                                    origin.z + 0.25,
                                    Items.STONE.getDefaultInstance()) {
                                @Override
                                public boolean canBeCollidedWith(Entity other) {
                                    return true;
                                }

                                @Override
                                public PushReaction getPistonPushReaction() {
                                    return PushReaction.IGNORE_ENTITY;
                                }
                            });
            var face = solid.getBoundingBox().minX;
            var start = solid.position();
            solid.setDeltaMovement(Vec3.ZERO);
            PistonFixture.advanceHalfBlock(helper, piston);

            helper.assertValueEqual(
                    solid.position(), start, "Ignore the solid drop during the push");
            helper.assertValueEqual(
                    solid.getDeltaMovement(), Vec3.ZERO, "No launch for ignored entities");
            helper.assertTrue(
                    Math.abs(blocked.getBoundingBox().maxX - face) < 1e-6,
                    "The solid drop stops the first lane");
            for (var drop : List.of(wall, other)) {
                helper.assertTrue(
                        Math.abs(drop.getBoundingBox().maxX - (origin.x + 1)) < 1e-6,
                        "Ordinary drops reach the wall together");
            }
            for (var drop : List.of(blocked, wall, other)) {
                helper.assertTrue(drop.horizontalCollision, "Horizontal collision");
                // Minecraft negates the eastward speed before multiplying by zero bounciness
                helper.assertValueEqual(
                        drop.getDeltaMovement().x, -0.0, "Collision cancels the launch");
            }
        }
        helper.succeed();
    }

    @GameTest
    public void retractingHoneyPushesBothTargetsWest(GameTestHelper helper) {
        checkPush(helper, Blocks.HONEY_BLOCK.defaultBlockState(), false, 0);
    }

    private static void checkPush(
            GameTestHelper helper, BlockState moved, boolean extending, double speed) {
        var cell = new BlockPos(2, 1, 2);
        var level = helper.getLevel();
        try (var entities = new TestEntities(helper)) {
            var near = entities.spawnTnt(cell);
            var far = PistonFixture.at(helper, cell).tnt();
            far.setPos(far.position().add(extending ? 0.25 : -0.25, 0, 0));
            entities.spawn(far);
            var piston = PistonFixture.placeMovingPiston(helper, cell, moved, extending);
            PistonFixture.advanceHalfBlock(helper, piston);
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
        try (var entities = new TestEntities(helper)) {
            var source = entities.spawnTnt(cell);
            var other = entities.spawnTnt(cell);
            var box = source.getBoundingBox();
            helper.assertTrue(
                    level.getEntityCollisions(source, box).isEmpty(), "TNT passes through TNT");
            helper.assertTrue(
                    level.getEntities(source, box).contains(other),
                    "Ordinary queries still find TNT");
            other.setPos(other.position().add(0, 16, 0));
            var boat = entities.spawnBoat(cell);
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
        }
        helper.succeed();
    }

    @GameTest
    public void mixedTntSectionTracksBoatsInSectionOrder(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var level = helper.getLevel();
        try (var entities = new TestEntities(helper)) {
            entities.dropNetherrack(cell);
            var first = entities.spawnBoat(cell);
            var second = entities.spawnBoat(cell);
            var stack = new ArrayList<PrimedTnt>();
            for (int i = 0; i < 8; i++) {
                stack.add(entities.spawnTnt(cell));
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
        }
        helper.succeed();
    }

    @GameTest
    public void tntIgnoresReturningDropsButStopsForSolidItems(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        var source = PistonFixture.at(helper, cell).tnt();
        var level = helper.getLevel();
        var box = source.getBoundingBox();
        try (var entities = new TestEntities(helper)) {
            var drop = entities.dropNetherrack(cell);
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
            entities.spawn(source);
            helper.assertTrue(level.getEntityCollisions(source, box).isEmpty(), "Ordinary drop");
            drop.setPos(source.position().add(0, 16, 0));
            helper.assertTrue(
                    level.getEntityCollisions(source, box).isEmpty(), "Drop left the section");
            drop.setPos(source.position());
            helper.assertTrue(
                    level.getEntities(source, box).contains(drop),
                    "Ordinary lookup finds the returning drop");
            entities.spawn(solid);
            var hits = level.getEntityCollisions(source, box);
            helper.assertValueEqual(hits.size(), 1, "Only the solid item blocks TNT");
            helper.assertValueEqual(
                    hits.getFirst().bounds(), solid.getBoundingBox(), "Solid item bounds");
            solid.discard();
            helper.assertTrue(
                    level.getEntityCollisions(source, box).isEmpty(), "Solid item removed");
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
        try (var entities = new TestEntities(helper)) {
            entities.spawn(solid);
            helper.assertValueEqual(
                    level.getEntityCollisions(source, source.getBoundingBox()).size(),
                    1,
                    "Solid TNT subclass");
        }
        helper.succeed();
    }

    @GameTest
    public void boatStopsTntBeforeTheWall(GameTestHelper helper) {
        var cell = new BlockPos(2, 1, 2);
        helper.setBlock(cell.north(), Blocks.OBSIDIAN);
        var tnt = PistonFixture.at(helper, cell).tnt();
        tnt.setPos(tnt.position().add(0, 0, 0.2));
        try (var entities = new TestEntities(helper)) {
            var boat = entities.spawnBoat(cell);
            double face = tnt.getBoundingBox().minZ - 0.125;
            boat.setPos(tnt.getX(), tnt.getY(), face - boat.getBbWidth() * 0.5);
            tnt.move(MoverType.PISTON, new Vec3(0, 0, -0.5));
            helper.assertTrue(tnt.horizontalCollision, "Northward push hit the boat");
            helper.assertTrue(
                    Math.abs(tnt.getBoundingBox().minZ - face) < 1e-6,
                    "TNT must stop at the boat before the block");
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
    public void downwardPushLandsOnTheSupportingBlock(GameTestHelper helper) {
        var cell = new BlockPos(2, 2, 2);
        helper.setBlock(cell.below(), Blocks.OBSIDIAN);
        var fixture = PistonFixture.at(helper, cell);
        var tnt = fixture.tnt();
        tnt.setPos(fixture.start().add(0, 0.125, 0));
        var push = new Vec3(0, -0.25, 0);
        tnt.move(MoverType.PISTON, push);
        helper.assertTrue(tnt.verticalCollision && tnt.onGround(), "Downward piston contact");
        helper.assertValueEqual(tnt.getY(), fixture.start().y, "Land on the top face");
        helper.assertFalse(
                PistonMovement.canSkipGroundRead(tnt, MoverType.PISTON, push), "Landing");
        helper.assertFalse(
                PistonMovement.canSkipGroundRead(tnt, MoverType.PISTON, PistonFixture.PUSH),
                "Grounded");
        helper.succeed();
    }

    @GameTest
    public void pushedItemSubclassReceivesTheSupportingBlock(GameTestHelper helper) {
        var cell = new BlockPos(2, 2, 2);
        helper.setBlock(cell.below(), Blocks.SOUL_SAND);
        var start = Vec3.atBottomCenterOf(helper.absolutePos(cell));
        var drop =
                new ItemEntity(
                        helper.getLevel(),
                        start.x,
                        start.y,
                        start.z,
                        Items.STONE.getDefaultInstance()) {
                    boolean checkedGround;

                    @Override
                    protected void checkFallDamage(
                            double dy, boolean grounded, BlockState state, BlockPos pos) {
                        helper.assertValueEqual(
                                pos, helper.absolutePos(cell.below()), "Ground position");
                        helper.assertTrue(
                                state.is(Blocks.SOUL_SAND), "Item callback sees soul sand");
                        checkedGround = true;
                        super.checkFallDamage(dy, grounded, state, pos);
                    }
                };
        drop.setDeltaMovement(1, 0, 0);
        drop.move(MoverType.PISTON, PistonFixture.PUSH);
        helper.assertTrue(drop.checkedGround, "Item received the fall callback");
        helper.assertValueEqual(drop.position(), start.add(PistonFixture.PUSH), "Clear item push");
        helper.assertValueEqual(
                drop.getDeltaMovement().x,
                (double) Blocks.SOUL_SAND.getSpeedFactor(),
                "Item speed");
        helper.succeed();
    }

    @GameTest
    public void blockedPushKeepsTheGroundLookup(GameTestHelper helper) {
        var cell = new BlockPos(1, 1, 1);
        helper.setBlock(cell.below(), Blocks.SOUL_SAND);
        helper.setBlock(cell.east(), Blocks.OBSIDIAN);
        var fixture = PistonFixture.at(helper, cell);
        var tnt = fixture.tnt();
        var push = PistonFixture.PUSH;
        tnt.setDeltaMovement(1, 0, 1);
        fixture.push();
        helper.assertTrue(tnt.horizontalCollision, "TNT reached the wall");
        helper.assertTrue(tnt.getDeltaMovement().x == 0, "Wall stops eastward velocity");
        helper.assertValueEqual(
                tnt.getDeltaMovement().z,
                (double) Blocks.SOUL_SAND.getSpeedFactor(),
                "Speed along the wall");
        helper.assertFalse(
                PistonMovement.canSkipGroundRead(tnt, MoverType.PISTON, push), "Wall contact");
        helper.succeed();
    }
}
