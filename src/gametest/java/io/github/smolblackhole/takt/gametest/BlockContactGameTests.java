package io.github.smolblackhole.takt.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class BlockContactGameTests {

    private static final double ITEM_WIDTH = 0.25;

    @GameTest
    public void movingContactsMatchVanilla(GameTestHelper helper) {
        // Captured from the unmodified Minecraft 26.3 BlockGetter with the same seed
        helper.assertValueEqual(
                movingTrace(), 0x824c2a7a42442662L, "Moving block traversal differs from Vanilla");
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
