package io.github.smolblackhole.takt.gametest.movement;

import io.github.smolblackhole.takt.gametest.fixtures.PistonFixture;
import io.github.smolblackhole.takt.gametest.fixtures.TestEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;

public final class HoneyPistonTests {
    private static final BlockPos CELL = new BlockPos(2, 1, 2);
    private static final double TOP = 15.0 / 16;

    @GameTest
    public void honeyCarriesGroundedDropsAtTheEdge(GameTestHelper helper) {
        var pos = helper.absolutePos(CELL);
        var origin = Vec3.atLowerCornerOf(pos);
        var piston =
                PistonFixture.placeMovingPiston(
                        helper, CELL, Blocks.HONEY_BLOCK.defaultBlockState(), true);
        PistonFixture.advanceHalfBlock(helper, piston);
        try (var entities = new TestEntities(helper)) {
            var supported = entities.dropNetherrack(CELL);
            var edge = entities.dropNetherrack(CELL);
            var outside = entities.dropNetherrack(CELL);
            var airborne = entities.dropNetherrack(CELL);
            supported.setPos(origin.add(-0.53125, TOP, 0.5));
            edge.setPos(origin.add(0.5, 1.0, 0.5));
            outside.setPos(origin.add(0.53125, 1.0, 0.5));
            airborne.setPos(origin.add(0, 1.0, 0.5));
            supported.setOnGround(true);
            edge.setOnGround(true);
            outside.setOnGround(true);
            airborne.setOnGround(false);
            helper.assertTrue(
                    supported.isSupportedBy(pos), "The drop overhangs its supporting block");
            helper.assertFalse(edge.isSupportedBy(pos), "The edge drop relies on its center");
            var ignored =
                    entities.spawn(
                            new ItemEntity(
                                    helper.getLevel(),
                                    origin.x,
                                    origin.y + TOP,
                                    origin.z + 0.25,
                                    Items.STONE.getDefaultInstance()) {
                                @Override
                                public PushReaction getPistonPushReaction() {
                                    return PushReaction.IGNORE_ENTITY;
                                }
                            });
            ignored.setOnGround(true);
            var before = ignored.position();
            PistonFixture.advanceHalfBlock(helper, piston);
            helper.assertValueEqual(
                    supported.position(),
                    origin.add(-0.03125, TOP, 0.5),
                    "Support carries an overhang");
            helper.assertValueEqual(
                    edge.position(), origin.add(1, 1, 0.5), "Center on the edge rides");
            helper.assertValueEqual(
                    outside.position(),
                    origin.add(0.53125, 1, 0.5),
                    "Overlap alone is insufficient");
            helper.assertValueEqual(
                    airborne.position(), origin.add(0, 1, 0.5), "Airborne drop stays put");
            helper.assertValueEqual(ignored.position(), before, "Ignored drop stays put");
        }
        helper.succeed();
    }

    @GameTest
    public void risingHoneyOnlyPushesDropsInItsSweep(GameTestHelper helper) {
        var cell = CELL.above();
        var pos = helper.absolutePos(cell);
        var origin = Vec3.atLowerCornerOf(pos);
        var piston =
                PistonFixture.placeMovingPiston(
                        helper.getLevel(),
                        pos,
                        Blocks.HONEY_BLOCK.defaultBlockState(),
                        Direction.UP,
                        true);
        try (var entities = new TestEntities(helper)) {
            var touching = entities.dropNetherrack(cell);
            var above = entities.dropNetherrack(cell);
            touching.setPos(origin.add(0.25, TOP - 1, 0.5));
            above.setPos(origin.add(0.75, 0.48, 0.5));
            touching.setOnGround(true);
            above.setOnGround(true);
            var before = above.position();
            PistonFixture.advanceHalfBlock(helper, piston);
            helper.assertTrue(
                    Math.abs(touching.getY() - (origin.y + TOP - 0.5 + 0.01)) < 1e-6,
                    "The face lifts the touching drop with piston clearance");
            helper.assertValueEqual(
                    above.position(), before, "Vertical honey carries no extra riders");
        }
        helper.succeed();
    }

    @GameTest
    public void retractingHoneyChecksRidersAfterThePush(GameTestHelper helper) {
        var origin = Vec3.atLowerCornerOf(helper.absolutePos(CELL));
        var piston =
                PistonFixture.placeMovingPiston(
                        helper, CELL, Blocks.HONEY_BLOCK.defaultBlockState(), false);
        try (var entities = new TestEntities(helper)) {
            var rider = entities.dropNetherrack(CELL);
            var top = origin.add(1.5, TOP, 0.5);
            rider.setPos(top.add(0, 1, 0));
            var pushed =
                    entities.spawn(
                            new ItemEntity(
                                    helper.getLevel(),
                                    origin.x + 0.75,
                                    origin.y + 0.1,
                                    origin.z + 0.5,
                                    Items.STONE.getDefaultInstance()) {
                                @Override
                                public void move(MoverType type, Vec3 delta) {
                                    super.move(type, delta);
                                    if (type == MoverType.PISTON) {
                                        rider.setPos(top);
                                        rider.setOnGround(true);
                                    }
                                }
                            });
            var start = pushed.position();
            PistonFixture.advanceHalfBlock(helper, piston);
            helper.assertTrue(pushed.getX() < start.x, "Retracting face pushes west");
            helper.assertValueEqual(
                    rider.position(), top.add(-0.5, 0, 0), "New rider moves in the same step");
        }
        helper.succeed();
    }
}
