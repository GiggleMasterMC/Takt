package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.features.tnt.ExplosionVisibility;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionVisibilityTests {
    @GameTest
    public void includeSamplesOutsideNarrowBoxes(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var level = helper.getLevel();
            var origin = fixture.origin();
            var center = Vec3.atCenterOf(origin);
            var target = fixture.spawn(fixture.charge(0, 0, 0));
            for (var side : new Direction[] {Direction.EAST, Direction.SOUTH}) {
                var cell = origin.relative(side);
                fixture.set(cell, Blocks.GLASS);
                var box =
                        new AABB(origin)
                                .deflate(0.375, 0.125, 0.375)
                                .move(side.getStepX() * 0.35, 0, side.getStepZ() * 0.35);
                target.setBoundingBox(box);
                helper.assertTrue(
                        ServerExplosion.getSeenPercent(center, target) < 1,
                        "Offset sample starts inside glass");
                helper.assertFalse(
                        ExplosionVisibility.canSkipRaycast(level, center, target),
                        "Narrow box needs live rays");
                int checks = GameTestPaths.sightChecks;
                fixture.explode(fixture.charge(0, 0, 0), Explosion.BlockInteraction.KEEP);
                helper.assertValueEqual(
                        GameTestPaths.sightChecks - checks,
                        1,
                        "Use installed exposure calculation");
                fixture.set(cell, Blocks.AIR);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void skipRaysAboveAFullFloor(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var floor = fixture.origin().below();
            fixture.set(floor, Blocks.OBSIDIAN);
            var source = fixture.charge(0, -0.4375, 0);
            var target = fixture.spawn(fixture.charge(0, -0.5, 0));
            var center = source.position();
            helper.assertValueEqual(
                    ServerExplosion.getSeenPercent(center, target), 1.0F, "Vanilla floor exposure");
            int before = GameTestPaths.sightChecks;
            fixture.explode(source, Explosion.BlockInteraction.KEEP);
            helper.assertValueEqual(
                    GameTestPaths.sightChecks - before,
                    GameTestPaths.enabled("mixin.tnt.visibility") ? 0 : 1,
                    "Stacked TNT sight checks");
            helper.assertValueEqual(
                    target.getDeltaMovement(), new Vec3(0, -0.9921875, 0), "Downward impulse");
        }
        helper.succeed();
    }

    @GameTest
    public void keepRaycastsForObstaclesAndFloorEdges(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var floor = fixture.origin().below();
            var target = fixture.charge(0, -0.5, 0);
            var center = target.position().add(0, 0.0625, 0);
            fixture.set(floor, Blocks.OBSIDIAN);
            helper.assertFalse(
                    ExplosionVisibility.canSkipRaycast(level, center.add(0, -0.1, 0), target),
                    "Center below floor");
            helper.assertFalse(
                    ExplosionVisibility.canSkipRaycast(level, center.add(0.5, 0, 0), target),
                    "Center on cell edge");
            fixture.set(floor, Blocks.OAK_FENCE);
            helper.assertFalse(
                    ExplosionVisibility.canSkipRaycast(level, center, target), "Protruding fence");
            helper.assertTrue(
                    ServerExplosion.getSeenPercent(center, target) < 1, "Fence blocks rays");
            fixture.set(floor, Blocks.OBSIDIAN);
            fixture.set(fixture.origin(), Blocks.GLASS);
            helper.assertFalse(
                    ExplosionVisibility.canSkipRaycast(level, center, target), "Occupied cell");
        }
        helper.succeed();
    }

    @GameTest
    public void leaveMissingChunksUnloaded(GameTestHelper helper) {
        var level = helper.getLevel();
        var pos = helper.absolutePos(BlockPos.ZERO).east(16384);
        int x = pos.getX() >> 4;
        int z = pos.getZ() >> 4;
        var chunks = level.getChunkSource();
        helper.assertTrue(chunks.getChunkNow(x, z) == null, "Distant chunk is absent");
        var center = Vec3.atCenterOf(pos);
        helper.assertFalse(
                ExplosionVisibility.isFullyVisible(level, center, new AABB(pos.east())),
                "Unknown sight line");
        helper.assertTrue(chunks.getChunkNow(x, z) == null, "Visibility did not load a chunk");
        helper.succeed();
    }

    @GameTest
    public void scanNegativeSectionEdgeOnce(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var cell = fixture.origin().atY(-16);
            var center = Vec3.atCenterOf(cell);
            var box = new AABB(cell.east(2)).deflate(0.25);
            for (var pos : BlockPos.betweenClosed(cell.below(), cell.east(2))) {
                fixture.set(pos, Blocks.AIR);
            }
            fixture.set(cell.south(), Blocks.GLASS);
            fixture.set(cell.below(), Blocks.GLASS);

            int before = GameTestPaths.blastChunkLookups;
            helper.assertTrue(
                    ExplosionVisibility.isFullyVisible(level, center, box),
                    "Ignore glass outside the clipped cells");
            helper.assertValueEqual(GameTestPaths.blastChunkLookups - before, 1, "One chunk read");

            var edge = box.move(0, -0.25, 0);
            helper.assertFalse(
                    ExplosionVisibility.isFullyVisible(level, center, edge),
                    "Bottom margin reaches the section below");
            fixture.set(cell.below(), Blocks.AIR);
            helper.assertTrue(
                    ExplosionVisibility.isFullyVisible(level, center, edge),
                    "Clear across the negative section boundary");

            fixture.set(cell.east(), Blocks.STONE);
            before = GameTestPaths.blastChunkLookups;
            helper.assertFalse(
                    ExplosionVisibility.isFullyVisible(level, center, box),
                    "Block inside the scan");
            helper.assertValueEqual(
                    GameTestPaths.blastChunkLookups - before, 1, "No second lookup");
        }
        helper.succeed();
    }

    @GameTest
    public void checkBothSidesOfAnExactSectionEdge(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.atSectionBoundary(helper)) {
            var level = helper.getLevel();
            var edge = fixture.origin();
            var center = Vec3.atCenterOf(edge.east(2));
            var box = new AABB(edge);
            fixture.set(edge.south(2), Blocks.OBSIDIAN);
            helper.assertTrue(
                    ExplosionVisibility.isFullyVisible(level, center, box),
                    "Off-path obsidian leaves the sight line clear");
            fixture.set(edge.west(), Blocks.GLASS);
            helper.assertFalse(
                    ExplosionVisibility.isFullyVisible(level, center, box),
                    "Ray extension can enter the neighboring section");
            fixture.set(edge.west(), Blocks.AIR);
            helper.assertTrue(
                    ExplosionVisibility.isFullyVisible(level, center, box),
                    "Removed glass no longer blocks the sight line");
        }
        helper.succeed();
    }

    @GameTest
    public void keepRayMarginWithinBuildHeight(GameTestHelper helper) {
        var level = helper.getLevel();
        var top = helper.absolutePos(BlockPos.ZERO).atY(level.getMaxY());
        var center = Vec3.atCenterOf(top);
        var box = new AABB(top);
        helper.assertTrue(
                ExplosionVisibility.isFullyVisible(level, center, box.deflate(0.01)),
                "Air inside the last buildable layer");
        helper.assertFalse(
                ExplosionVisibility.isFullyVisible(level, center, box),
                "A ray crossing the build limit needs the original raycast");
        helper.succeed();
    }

    @GameTest
    public void respectBlocksPlacedByEarlierTargets(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var source = fixture.charge(0, 0, 0);
            var wall = fixture.origin().east();
            var blocker =
                    new PrimedTnt(
                            helper.getLevel(),
                            source.getX() - 2,
                            source.getY(),
                            source.getZ(),
                            null) {
                        @Override
                        public void pushFromExplosion(Vec3 delta) {
                            fixture.set(wall, Blocks.GLASS);
                            super.pushFromExplosion(delta);
                        }
                    };
            fixture.spawn(blocker);
            var target = fixture.spawn(fixture.charge(3, 0, 0));
            fixture.explode(source, Explosion.BlockInteraction.KEEP);
            helper.assertTrue(
                    helper.getLevel().getBlockState(wall).is(Blocks.GLASS),
                    "First target placed the wall");
            helper.assertValueEqual(
                    target.getDeltaMovement(), Vec3.ZERO, "Glass stopped the later push");
        }
        helper.succeed();
    }

    @GameTest
    public void recheckTheSectionAfterBlockChanges(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var cell = fixture.origin();
            var center = Vec3.atCenterOf(cell);
            var target = fixture.charge(3, 0, 0);
            int before = GameTestPaths.blastChunkLookups;
            helper.assertTrue(
                    ExplosionVisibility.isFullyVisible(level, center, target.getBoundingBox()),
                    "Open air");
            helper.assertValueEqual(GameTestPaths.blastChunkLookups - before, 1, "One air lookup");
            helper.assertTrue(ServerExplosion.getSeenPercent(center, target) == 1, "Full exposure");
            var obstacle = cell.east();
            fixture.set(obstacle, Blocks.STONE);
            helper.assertFalse(
                    ExplosionVisibility.isFullyVisible(level, center, target.getBoundingBox()),
                    "Block inserted");
            helper.assertTrue(ServerExplosion.getSeenPercent(center, target) < 1, "Blocked rays");
            fixture.set(obstacle, Blocks.AIR);
            helper.assertTrue(
                    ExplosionVisibility.isFullyVisible(level, center, target.getBoundingBox()),
                    "Air restored");
            for (var side : Direction.values()) {
                var near = center.relative(side, 7);
                var adjacent = center.relative(side, 9);
                target.setPos(near);
                helper.assertTrue(
                        ExplosionVisibility.isFullyVisible(
                                level, adjacent, target.getBoundingBox()),
                        "Center across " + side);
                target.setPos(adjacent);
                helper.assertTrue(
                        ExplosionVisibility.isFullyVisible(level, near, target.getBoundingBox()),
                        "Target across " + side);
                fixture.set(cell.relative(side, 8), Blocks.GLASS);
                helper.assertFalse(
                        ExplosionVisibility.isFullyVisible(level, near, target.getBoundingBox()),
                        "Blocked across " + side);
                fixture.set(cell.relative(side, 8), Blocks.AIR);
            }
        }
        helper.succeed();
    }
}
