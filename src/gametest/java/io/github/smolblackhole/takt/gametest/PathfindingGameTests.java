package io.github.smolblackhole.takt.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

public final class PathfindingGameTests {
    private static final int WALL_MIN = 1;
    private static final int WALL_MAX = 8;
    private static final int FLOOR_Y = 1;
    private static final int FEET_Y = FLOOR_Y + 1;
    private static final int DIVIDER_X = 4;
    private static final BlockPos SHORT_PASSAGE = new BlockPos(DIVIDER_X, FEET_Y, 4);
    private static final BlockPos DETOUR_PASSAGE = new BlockPos(DIVIDER_X, FEET_Y, 6);
    private static final BlockPos START = new BlockPos(2, FEET_Y, SHORT_PASSAGE.getZ());
    private static final BlockPos DESTINATION = new BlockPos(7, FEET_Y, SHORT_PASSAGE.getZ());

    @GameTest(maxTicks = 200)
    public void groundNavigationReplansThroughTheOtherPassageWhenBlocked(GameTestHelper helper) {
        buildPen(helper);
        new Detour(helper).run();
    }

    @GameTest
    public void equivalentMobFixturesChooseTheSameSeededRoute(GameTestHelper helper) {
        buildPen(helper);
        var first = spawnCow(helper);
        var second = spawnCow(helper);
        helper.startSequence()
                .thenWaitUntil(
                        () ->
                                helper.assertTrue(
                                        first.onGround() && second.onGround(),
                                        "Both cows stand on the floor"))
                .thenExecute(() -> compareRoutes(helper, first, second))
                .thenSucceed();
    }

    private static Cow spawnCow(GameTestHelper helper) {
        var cow = helper.spawn(EntityTypes.COW, START);
        cow.removeAllGoals(goal -> true);
        return cow;
    }

    private static void compareRoutes(GameTestHelper helper, Cow first, Cow second) {
        var target = helper.absolutePos(DESTINATION);
        first.getRandom().setSeed(41_209L);
        second.getRandom().setSeed(41_209L);
        var firstPath = first.getNavigation().createPath(target, 0);
        var secondPath = second.getNavigation().createPath(target, 0);
        helper.assertTrue(firstPath != null && firstPath.canReach(), "First route reaches target");
        helper.assertTrue(
                secondPath != null && secondPath.canReach(), "Second route reaches target");
        helper.assertValueEqual(
                secondPath.getNodeCount(), firstPath.getNodeCount(), "Route node count parity");
        for (int index = 0; index < firstPath.getNodeCount(); index++) {
            helper.assertValueEqual(
                    secondPath.getNode(index).asBlockPos(),
                    firstPath.getNode(index).asBlockPos(),
                    "Seeded route node parity at index " + index);
        }
    }

    private static final class Detour {
        private final GameTestHelper test;
        private final Cow cow;
        private final BlockPos target;
        private final BlockPos shortPassage;
        private final BlockPos detour;
        private Path initialPath;
        private Vec3 departure;

        Detour(GameTestHelper test) {
            this.test = test;
            cow = spawnCow(test);
            target = test.absolutePos(DESTINATION);
            shortPassage = test.absolutePos(SHORT_PASSAGE);
            detour = test.absolutePos(DETOUR_PASSAGE);
        }

        void run() {
            test.startSequence()
                    .thenWaitUntil(
                            () ->
                                    test.assertTrue(
                                            cow.onGround(), "Cow is standing on the pen floor"))
                    .thenExecute(this::startRoute)
                    .thenWaitUntil(this::expectMovement)
                    .thenExecute(this::blockPassage)
                    .thenWaitUntil(this::expectDetour)
                    .thenWaitUntil(this::expectArrival)
                    .thenSucceed();
        }

        private void startRoute() {
            departure = cow.position();
            var navigation = cow.getNavigation();
            initialPath = navigation.createPath(target, 0);
            test.assertTrue(
                    initialPath != null && initialPath.canReach(),
                    "The initial path reaches the target");
            test.assertTrue(
                    visits(initialPath, shortPassage), "The initial route uses the nearer opening");
            test.assertFalse(visits(initialPath, detour), "The initial route has no detour");
            test.assertTrue(
                    navigation.moveTo(initialPath, 1.0), "The mob started following the path");
        }

        private void expectMovement() {
            test.assertTrue(
                    cow.position().subtract(departure).horizontalDistanceSqr() > 0,
                    "The mob began moving along the original route");
        }

        private void blockPassage() {
            // Close the head space first so the first update blocks a cow
            test.setBlock(SHORT_PASSAGE.above(), Blocks.STONE);
            test.setBlock(SHORT_PASSAGE, Blocks.STONE);
        }

        private void expectDetour() {
            var replacement = cow.getNavigation().getPath();
            test.assertTrue(
                    replacement != null && replacement != initialPath && replacement.canReach(),
                    "Navigation replaced the active path with one that reaches the target");
            test.assertTrue(
                    visits(replacement, detour), "The replacement path crosses the other opening");
            test.assertFalse(
                    visits(replacement, shortPassage),
                    "The replacement avoids the blocked opening");
        }

        private void expectArrival() {
            test.assertTrue(
                    cow.position().closerThan(Vec3.atBottomCenterOf(target), 0.9),
                    "The mob followed the detour to its original target");
        }
    }

    private static void buildPen(GameTestHelper helper) {
        for (int x = WALL_MIN; x <= WALL_MAX; x++) {
            for (int z = WALL_MIN; z <= WALL_MAX; z++) {
                helper.setBlock(x, FLOOR_Y, z, Blocks.STONE);
                boolean perimeter =
                        x == WALL_MIN || x == WALL_MAX || z == WALL_MIN || z == WALL_MAX;
                boolean divider =
                        x == DIVIDER_X && z != SHORT_PASSAGE.getZ() && z != DETOUR_PASSAGE.getZ();
                if (perimeter || divider) {
                    helper.setBlock(x, FEET_Y, z, Blocks.STONE);
                    helper.setBlock(x, FEET_Y + 1, z, Blocks.STONE);
                }
            }
        }
    }

    private static boolean visits(Path path, BlockPos position) {
        for (int index = 0; index < path.getNodeCount(); index++) {
            if (path.getNode(index).asBlockPos().equals(position)) {
                return true;
            }
        }
        return false;
    }
}
