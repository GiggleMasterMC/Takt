package taktprobe;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class BlockTraversalProbe implements DedicatedServerModInitializer {

    @Override
    public void onInitializeServer() {
        var random = new Random(18472);
        for (int i = 0; i < 16_384; i++) {
            double x = random.nextDouble(-100, 100);
            double y = random.nextDouble(-64, 200);
            double z = random.nextDouble(-100, 100);
            assertStationary(
                    new AABB(
                            x,
                            y,
                            z,
                            x + random.nextDouble(2.5),
                            y + random.nextDouble(2.5),
                            z + random.nextDouble(2.5)),
                    random.nextInt(1, 70));
        }

        assertStationary(new AABB(-0.2, -0.2, -0.2, 0.1, 0.1, 0.1), 8);
        assertStationary(new AABB(1, 1, 1, 1, 1, 1), Integer.MAX_VALUE);
        assertStationary(new AABB(-1100, 0, 0, 1.1, 0.1, 0.1), 3);
        assertStationary(new AABB(Double.NaN, 0, 0, 1, 0, 0), 3);
        assertStationary(new AABB(Integer.MIN_VALUE - 0.25, 0, 0, Integer.MIN_VALUE, 0, 0), 3);
        assertStationary(new AABB(Integer.MAX_VALUE - 1, 0, 0, Integer.MAX_VALUE, 0, 0), 3);

        double threshold = Math.sqrt(Mth.square(1.0E-5F));
        var oldBlock = new Visit(new BlockPos(0, 0, 0), 0);
        var newBlock = new Visit(new BlockPos(1, 0, 0), 0);
        assertMotion(Math.nextDown(threshold), List.of(newBlock));
        assertMotion(threshold, List.of(oldBlock, newBlock));
        assertMotion(Math.nextUp(threshold), List.of(oldBlock, newBlock));
        assertMotion(1, List.of(oldBlock, new Visit(newBlock.position(), 1)));
        System.out.println("BLOCK_TRAVERSAL_PARITY_OK");
    }

    private static void assertStationary(AABB box, int stopAfter) {
        var expected = BlockPos.betweenClosed(box).iterator();
        class StationaryVisitor implements BlockGetter.BlockStepVisitor {
            private int count;
            private BlockPos cursor;

            @Override
            public boolean visit(BlockPos position, int step) {
                if (step != 0
                        || !expected.hasNext()
                        || !expected.next().equals(position)
                        || (cursor != null && cursor != position)) {
                    throw new AssertionError(
                            "Stationary visit differs from the Vanilla iterator for " + box);
                }
                cursor = position;
                return ++count < stopAfter;
            }
        }
        var visitor = new StationaryVisitor();
        boolean finished =
                BlockGetter.forEachBlockIntersectedBetween(Vec3.ZERO, Vec3.ZERO, box, visitor);
        if (finished != (visitor.count < stopAfter) || (finished && expected.hasNext())) {
            throw new AssertionError(
                    "Stationary traversal changed its stopping behavior for " + box);
        }
    }

    private static void assertMotion(double deltaX, List<Visit> expected) {
        AABB box = new AABB(1, 0.2, 0.2, 1.4, 0.4, 0.4);
        var visited = new ArrayList<Visit>();
        boolean finished =
                BlockGetter.forEachBlockIntersectedBetween(
                        Vec3.ZERO,
                        new Vec3(deltaX, 0, 0),
                        box,
                        (position, step) -> {
                            visited.add(new Visit(position.immutable(), step));
                            return true;
                        });
        if (!finished || !visited.equals(expected)) {
            throw new AssertionError(
                    "Unexpected traversal for horizontal motion of " + deltaX + ": " + visited);
        }
    }

    private record Visit(BlockPos position, int step) {}
}
