package io.github.smolblackhole.takt.gametest.movement;

import io.github.smolblackhole.takt.math.VoxelCrossing;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class BlockContactTests {

    private static final double ITEM_WIDTH = 0.25;

    @GameTest
    public void movingContactsMatchVanilla(GameTestHelper helper) {
        // Captured from the unmodified Minecraft 26.3 BlockGetter with the same seed
        helper.assertValueEqual(
                movingTrace(), 0x824c2a7a42442662L, "Moving block traversal differs from Vanilla");
        helper.succeed();
    }

    @GameTest
    public void shortSweepsVisitOnlyNewBlocksAtTheEnd(GameTestHelper helper) {
        // The destination adds X=1 while Vanilla's swept corner stays in X=0
        var movement = new Vec3(0.125, 0, -0.03125);
        var center = new Vec3(0.9375, 0.375, 0.375);
        var box = AABB.ofSize(center, ITEM_WIDTH, ITEM_WIDTH, ITEM_WIDTH);
        helper.assertTrue(
                VoxelCrossing.canSkipIntermediateCells(box, movement), "Sweep should be direct");
        var trace = sweep(Vec3.ZERO, movement, box, Integer.MAX_VALUE);
        helper.assertTrue(trace.completed(), "Both endpoints completed");
        helper.assertValueEqual(
                trace.blocks(), List.of(BlockPos.ZERO, BlockPos.ZERO.east()), "Unexpected blocks");
        helper.assertValueEqual(trace.steps(), List.of(0, 1), "Unexpected contact steps");
        helper.succeed();
    }

    @GameTest
    public void pistonSweepsPreserveTntContacts(GameTestHelper helper) {
        double size = 0.98;
        var left = new BlockPos(-SectionPos.SECTION_SIZE - 1, 0, 0);
        var right = left.east();
        for (var start : List.of(left, right)) {
            int sign = start.equals(left) ? 1 : -1;
            var from = Vec3.atCenterOf(start);
            var to = from.add(sign * 0.4, 0, 0);
            var box = AABB.ofSize(to, size, size, size);
            helper.assertTrue(
                    VoxelCrossing.canSkipIntermediateCells(box, to.subtract(from)),
                    "A centered TNT push only reaches the adjacent cell");
            var trace = sweep(from, to, box, Integer.MAX_VALUE);
            helper.assertValueEqual(
                    trace.blocks(), List.of(start, start.offset(sign, 0, 0)), "Order");
            helper.assertValueEqual(trace.steps(), List.of(0, 1), "Steps");
            helper.assertFalse(sweep(from, to, box, 1).completed(), "Visitor cancellation");
            helper.assertFalse(
                    VoxelCrossing.canSkipIntermediateCells(box, new Vec3(sign * 0.4, 0, 0.1)),
                    "Diagonal sweep");
        }
        helper.succeed();
    }

    @GameTest
    public void shortAxisPushVisitsAdjacentCellOnce(GameTestHelper helper) {
        var start = new BlockPos(-16, 15, 0);
        var from = Vec3.atCenterOf(start);
        for (var direction : Direction.values()) {
            var movement = direction.getUnitVec3().scale(0.51);
            var to = from.add(movement);
            var box = AABB.ofSize(to, 0.98, 0.98, 0.98);
            helper.assertTrue(
                    VoxelCrossing.canSkipIntermediateCells(box, movement),
                    "Expected direct visit for " + direction);
            var trace = sweep(from, to, box, 2);
            helper.assertValueEqual(
                    trace.blocks(), List.of(start, start.relative(direction)), "Contact order");
            helper.assertValueEqual(trace.steps(), List.of(0, 1), "Contact steps");
            helper.assertFalse(trace.completed(), "Stop at the second cell");
        }
        helper.succeed();
    }

    @GameTest
    public void horizontalPushVisitsEachLayerOfTheNextColumnOnce(GameTestHelper helper) {
        var start = new BlockPos(-16, 15, 0);
        for (var direction :
                List.of(Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH)) {
            var movement = direction.getUnitVec3().scale(0.51);
            var next = start.relative(direction);
            var expected = List.of(start, start.above(), next, next.above());
            var from = Vec3.atCenterOf(start).add(0, 0.5, 0);
            var to = from.add(movement);
            var item = AABB.ofSize(to, ITEM_WIDTH, ITEM_WIDTH, ITEM_WIDTH);
            var mob = AABB.ofSize(to, 0.6, 1.95, 0.6);
            for (var box : List.of(item, mob)) {
                helper.assertTrue(
                        VoxelCrossing.canSkipIntermediateCells(box, movement),
                        "Stable contact layers for " + direction);
                assertVisits(helper, from, to, box, expected, List.of(0, 0, 1, 1));
            }
        }
        helper.succeed();
    }

    @GameTest
    public void inwardClipCanAddContactsAboveBothColumns(GameTestHelper helper) {
        var from = new Vec3(0.5, 1, 0.5);
        var to = from.add(0.51, 0, 0);
        var box = AABB.ofSize(to, 0.6, 2.0 - 0.5 * Mth.EPSILON, 0.6);
        helper.assertFalse(
                VoxelCrossing.canSkipIntermediateCells(box, to.subtract(from)),
                "Clipping the lower corner can move the upper face past Y=2");
        var start = BlockPos.ZERO;
        var next = start.east();
        assertVisits(
                helper,
                from,
                to,
                box,
                List.of(start, start.above(), next, next.above(), start.above(2), next.above(2)),
                List.of(0, 0, 1, 1, 1, 1));
        helper.succeed();
    }

    @GameTest
    public void twoCellFallbackKeepsVanillaStepsAndCancellation(GameTestHelper helper) {
        // Cover the zero packed position and signed chunk boundaries in both directions
        for (int boundary : new int[] {-SectionPos.SECTION_SIZE, 0, SectionPos.SECTION_SIZE}) {
            double centerOnLeft = boundary - ITEM_WIDTH;
            double centerOnRight = boundary + ITEM_WIDTH / 2;
            // Touch the floor so both directions exercise the boundary fallback
            var left = new Vec3(centerOnLeft, ITEM_WIDTH / 2, 0.375);
            var right = new Vec3(centerOnRight, left.y, left.z);
            var rightCell = new BlockPos(boundary, 0, 0);
            assertTwoCellSweep(helper, left, right, rightCell.west(), rightCell);
            assertTwoCellSweep(helper, right, left, rightCell, rightCell.west());
        }
        helper.succeed();
    }

    private static void assertTwoCellSweep(
            GameTestHelper helper, Vec3 from, Vec3 to, BlockPos first, BlockPos second) {
        var box = AABB.ofSize(to, ITEM_WIDTH, ITEM_WIDTH, ITEM_WIDTH);
        helper.assertTrue(
                !VoxelCrossing.canSkipIntermediateCells(box, to.subtract(from)),
                "The moving corner must cross a face to exercise the two-cell fallback");
        assertVisits(helper, from, to, box, List.of(first, second), List.of(0, 1));
    }

    private static void assertVisits(
            GameTestHelper helper,
            Vec3 from,
            Vec3 to,
            AABB box,
            List<BlockPos> expected,
            List<Integer> steps) {
        for (int visitLimit = 1; visitLimit <= expected.size() + 1; visitLimit++) {
            var trace = sweep(from, to, box, visitLimit);
            int expectedVisits = Math.min(visitLimit, expected.size());
            helper.assertValueEqual(
                    trace.blocks(), expected.subList(0, expectedVisits), "Contact order");
            helper.assertValueEqual(
                    trace.steps(), steps.subList(0, expectedVisits), "Contact steps");
            helper.assertValueEqual(
                    trace.completed(), visitLimit > expected.size(), "Cancellation result");
        }
    }

    @GameTest
    public void preservesOrdinaryVoxelCrossingTimes(GameTestHelper helper) {
        double halfTick = 0.5;
        helper.assertValueEqual(
                VoxelCrossing.normalizeInitialTime(halfTick, Vec3.ZERO),
                halfTick,
                "A finite face time stays unchanged");
        helper.assertValueEqual(
                VoxelCrossing.normalizeInitialTime(Double.POSITIVE_INFINITY, Vec3.ZERO),
                Double.POSITIVE_INFINITY,
                "An axis that never crosses stays unchanged");
        helper.assertValueEqual(
                VoxelCrossing.normalizeInitialTime(Double.NaN, Vec3.ZERO),
                0.0,
                "A missing face time at a finite corner starts at zero");
        helper.succeed();
    }

    @GameTest
    public void itemSweepNearBlockBoundaries(GameTestHelper helper) {
        var boundary = new BlockPos(-SectionPos.SECTION_SIZE, 1, SectionPos.SECTION_SIZE);
        // Leave the far face just past the X boundary and straddle the Y and Z boundaries
        double pastBoundary = 5e-5;
        var to =
                new Vec3(
                        boundary.getX() - ITEM_WIDTH / 2 + pastBoundary,
                        boundary.getY(),
                        boundary.getZ());
        var expected = new HashSet<BlockPos>();
        for (var position : BlockPos.betweenClosed(boundary.offset(-1, -1, -1), boundary)) {
            expected.add(position.immutable());
        }

        // Bracket a one-block sweep on X while Y and Z each travel half a block
        double unitSweep = 1 - ITEM_WIDTH;
        double sweepAdjustment = 2 * pastBoundary;
        assertItemSweep(helper, to.add(-unitSweep + sweepAdjustment, -0.5, -0.5), to, expected);

        // The longer sweep starts across the preceding X boundary, so it visits a ninth block
        expected.add(boundary.offset(-2, -1, -1));
        assertItemSweep(helper, to.add(-unitSweep - sweepAdjustment, -0.5, -0.5), to, expected);
        helper.succeed();
    }

    @GameTest
    public void movingContactVisitsWaterThenLava(GameTestHelper helper) {
        // Leave an air block between the fluids so placement doesn't turn the lava into obsidian
        var water = new BlockPos(0, 0, 0);
        var lava = new BlockPos(2, 0, 0);
        helper.setBlock(water, Blocks.WATER);
        helper.setBlock(lava, Blocks.LAVA);

        Vec3 from = Vec3.atCenterOf(helper.absolutePos(water));
        Vec3 to = Vec3.atCenterOf(helper.absolutePos(lava));
        var fluids = new ArrayList<String>();
        boolean finished =
                BlockGetter.forEachBlockIntersectedBetween(
                        from,
                        to,
                        AABB.ofSize(to, ITEM_WIDTH, ITEM_WIDTH, ITEM_WIDTH),
                        (position, step) -> {
                            var fluid = helper.getLevel().getFluidState(position);
                            if (fluid.is(FluidTags.WATER)) {
                                fluids.add("water");
                            } else if (fluid.is(FluidTags.LAVA)) {
                                fluids.add("lava");
                            }
                            return true;
                        });
        helper.assertTrue(finished, "Fluid traversal stopped early");
        helper.assertValueEqual(fluids, List.of("water", "lava"), "Unexpected fluid visits");
        helper.succeed();
    }

    private static void assertItemSweep(
            GameTestHelper helper, Vec3 from, Vec3 to, Set<BlockPos> expected) {
        var box = AABB.ofSize(to, ITEM_WIDTH, ITEM_WIDTH, ITEM_WIDTH);
        var trace = sweep(from, to, box, Integer.MAX_VALUE);
        var visited = trace.blocks();
        helper.assertTrue(trace.completed(), "Item traversal stopped unexpectedly");
        helper.assertValueEqual(new HashSet<>(visited), expected, "Unexpected item sweep blocks");
        helper.assertValueEqual(visited.size(), expected.size(), "Item sweep visited blocks twice");

        // Both sweeps start in at most two blocks, so the fourth visit happens after the start
        int stopAfter = 4;
        var stopped = sweep(from, to, box, stopAfter);
        helper.assertFalse(stopped.completed(), "Item sweep ignored visitor cancellation");
        helper.assertValueEqual(
                stopped.blocks(),
                visited.subList(0, stopAfter),
                "Unexpected visit before cancellation");
    }

    private record Sweep(List<BlockPos> blocks, List<Integer> steps, boolean completed) {}

    private static Sweep sweep(Vec3 from, Vec3 to, AABB box, int limit) {
        var blocks = new ArrayList<BlockPos>();
        var steps = new ArrayList<Integer>();
        boolean completed =
                BlockGetter.forEachBlockIntersectedBetween(
                        from,
                        to,
                        box,
                        (position, step) -> {
                            blocks.add(position.immutable());
                            steps.add(step);
                            return blocks.size() < limit;
                        });
        return new Sweep(blocks, steps, completed);
    }

    private static long movingTrace() {
        var trace = new Trace();
        var chunkEdgeBox = boxAcrossChunkEdges();
        var horizontalTie = new Vec3(1, -0.5, 1);
        var negativeZLeads = new Vec3(-0.75, 0.25, -2.0);
        var positiveXLeads = new Vec3(5, 2, -3);
        trace.record(Vec3.ZERO, horizontalTie, chunkEdgeBox, Integer.MAX_VALUE);
        // Stop counts reach past the start box so each horizontal axis order stops in the sweep
        trace.record(Vec3.ZERO, negativeZLeads, chunkEdgeBox, 4);
        trace.record(Vec3.ZERO, positiveXLeads, chunkEdgeBox, 11);

        // Check the switch from stationary traversal to a sweep on both sides of the Vanilla
        // threshold
        double threshold = Math.sqrt(Mth.square(1.0E-5F));
        trace.record(Vec3.ZERO, new Vec3(Math.nextDown(threshold), 0, 0), chunkEdgeBox, 3);
        trace.record(Vec3.ZERO, new Vec3(threshold, 0, 0), chunkEdgeBox, Integer.MAX_VALUE);
        trace.record(
                Vec3.ZERO, new Vec3(Math.nextUp(threshold), 0, 0), chunkEdgeBox, Integer.MAX_VALUE);

        // The fast path leaves out-of-world bounds and NaN to Vanilla, even when the visitor stops
        // early
        int worldEdge = Level.MAX_LEVEL_SIZE;
        var outsideWorld = new AABB(worldEdge, 0, 0, worldEdge + 1, 0, 0);
        trace.record(Vec3.ZERO, new Vec3(0.5, 0, 0), outsideWorld, 2);
        trace.record(Vec3.ZERO, new Vec3(0.5, 0, 0), new AABB(Double.NaN, 0, 0, 1, 0, 0), 1);

        // The fixed seed mixes signed motion, boxes up to 2.5 blocks wide and early exits
        var random = new Random(9631);
        for (int i = 0; i < 2048; i++) {
            double x = random.nextDouble(-100, 100);
            double y = random.nextDouble(-64, 250);
            double z = random.nextDouble(-100, 100);
            var box =
                    new AABB(
                            x,
                            y,
                            z,
                            x + random.nextDouble(2.5),
                            y + random.nextDouble(2.5),
                            z + random.nextDouble(2.5));
            var from = new Vec3(x, y, z);
            var to =
                    from.add(
                            random.nextDouble(-6, 6),
                            random.nextDouble(-3, 3),
                            random.nextDouble(-6, 6));
            trace.record(from, to, box, i % 2 == 0 ? Integer.MAX_VALUE : random.nextInt(1, 30));
        }
        return trace.hash;
    }

    private static AABB boxAcrossChunkEdges() {
        int negativeXChunkBoundary = -SectionPos.SECTION_SIZE;
        int positiveZChunkBoundary = SectionPos.SECTION_SIZE;
        int verticalBlockBoundary = 1;
        double beforeChunkEdge = 0.1;
        double afterChunkEdge = 0.15;
        double belowBlockEdge = 0.2;
        double aboveBlockEdge = 0.05;

        // Cross X=-16 and Z=16 with a quarter-block span so flooring selects both chunks cleanly
        // Cross Y=1 as well so the traversal has two layers in its outer loop
        return new AABB(
                negativeXChunkBoundary - beforeChunkEdge,
                verticalBlockBoundary - belowBlockEdge,
                positiveZChunkBoundary - beforeChunkEdge,
                negativeXChunkBoundary + afterChunkEdge,
                verticalBlockBoundary + aboveBlockEdge,
                positiveZChunkBoundary + afterChunkEdge);
    }

    /** Folds visits in order, including their step and whether each call finished */
    private static final class Trace implements BlockGetter.BlockStepVisitor {
        private long hash;
        private int remaining;

        void record(Vec3 from, Vec3 to, AABB box, int stopAfter) {
            remaining = stopAfter;
            boolean finished = BlockGetter.forEachBlockIntersectedBetween(from, to, box, this);
            hash = 31 * hash + (finished ? 1 : 0);
        }

        @Override
        public boolean visit(BlockPos position, int step) {
            hash = 31 * hash + position.asLong();
            hash = 31 * hash + step;
            return --remaining > 0;
        }
    }
}
