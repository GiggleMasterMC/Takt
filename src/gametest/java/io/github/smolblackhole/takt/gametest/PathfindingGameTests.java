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

        var cow = helper.spawn(EntityTypes.COW, START);
        // Remove competing goals so ordinary path updates drive the cow
        cow.removeAllGoals(goal -> true);
        helper.startSequence()
                .thenWaitUntil(
                        () ->
                                helper.assertTrue(
                                        cow.onGround(), "The cow is standing on the pen floor"))
                .thenExecute(() -> blockActiveRoute(helper, cow));
    }

    private static void blockActiveRoute(GameTestHelper helper, Cow cow) {
        var navigation = cow.getNavigation();
        var target = helper.absolutePos(DESTINATION);
        var initialPath = navigation.createPath(target, 0);
        var shortPassage = helper.absolutePos(SHORT_PASSAGE);
        var detour = helper.absolutePos(DETOUR_PASSAGE);
        helper.assertTrue(
                initialPath != null && initialPath.canReach(),
                "The initial path reaches the target");
        helper.assertTrue(
                visits(initialPath, shortPassage), "The initial route uses the nearer opening");
        helper.assertTrue(!visits(initialPath, detour), "The initial route has no detour");
        helper.assertTrue(
                navigation.moveTo(initialPath, 1.0), "The mob started following the path");

        var departure = cow.position();
        helper.startSequence()
                .thenWaitUntil(
                        () ->
                                helper.assertTrue(
                                        cow.position().subtract(departure).horizontalDistanceSqr()
                                                > 0,
                                        "The mob began moving along the original route"))
                .thenExecute(
                        () -> {
                            // Close the head space first so the first update blocks a cow
                            helper.setBlock(SHORT_PASSAGE.above(), Blocks.STONE);
                            helper.setBlock(SHORT_PASSAGE, Blocks.STONE);
                        })
                .thenWaitUntil(
                        () -> {
                            var replacement = navigation.getPath();
                            helper.assertTrue(
                                    replacement != null
                                            && replacement != initialPath
                                            && replacement.canReach(),
                                    "Navigation replaced the active path with one that reaches the target");
                            helper.assertTrue(
                                    visits(replacement, detour),
                                    "The replacement path crosses the other opening");
                            helper.assertTrue(
                                    !visits(replacement, shortPassage),
                                    "The replacement avoids the blocked opening");
                        })
                .thenWaitUntil(
                        () ->
                                helper.assertTrue(
                                        cow.position()
                                                .closerThan(Vec3.atBottomCenterOf(target), 0.9),
                                        "The mob followed the detour to its original target"))
                .thenSucceed();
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
