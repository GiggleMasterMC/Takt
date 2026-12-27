package io.github.smolblackhole.takt.gametest.movement;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonStructureResolver;

public final class PistonStructureTests {
    private static final BlockPos BASE = new BlockPos(1, 3, 3);

    @GameTest
    public void honeyBranchesShareThePushLimit(GameTestHelper helper) {
        helper.setBlock(BASE, Blocks.PISTON);
        var expected = new ArrayList<BlockPos>();
        for (var row : List.of(BASE, BASE.north(), BASE.south())) {
            for (int i = 1; i <= 4; i++) {
                var cell = row.east(i);
                helper.setBlock(cell, Blocks.HONEY_BLOCK);
                expected.add(helper.absolutePos(cell));
            }
        }
        var end = BASE.east(5);
        helper.setBlock(end.below(), Blocks.STONE);
        helper.setBlock(end, Blocks.TORCH);
        var resolver =
                new PistonStructureResolver(
                        helper.getLevel(), helper.absolutePos(BASE), Direction.EAST, true);
        helper.assertTrue(resolver.resolve(), "Twelve blocks can move and break a torch");
        helper.assertValueEqual(
                resolver.getToPush(), expected, "Center row before north and south");
        helper.assertValueEqual(
                resolver.getToDestroy(), List.of(helper.absolutePos(end)), "Only the torch breaks");

        var extra = BASE.east(4).south().above();
        helper.setBlock(extra, Blocks.STONE);
        helper.assertFalse(resolver.resolve(), "A thirteenth block on a branch stops the push");
        helper.setBlock(extra, Blocks.CAVE_AIR);
        helper.assertTrue(resolver.resolve(), "Removing the extra block frees the piston");
        helper.assertValueEqual(resolver.getToPush(), expected, "The original order is restored");
        helper.setBlock(end.north(), Blocks.OBSIDIAN);
        helper.assertFalse(
                resolver.resolve(), "An immovable block in front of one row stops all three");
        helper.succeed();
    }

    @GameTest
    public void retractingSlimePullsOnlyAttachedBlocks(GameTestHelper helper) {
        helper.setBlock(BASE, Blocks.STICKY_PISTON);
        var slime = BASE.east(2);
        helper.setBlock(slime, Blocks.SLIME_BLOCK);
        helper.setBlock(slime.below(), Blocks.OBSIDIAN);
        helper.setBlock(slime.north(), Blocks.HONEY_BLOCK);
        helper.setBlock(slime.above(), Blocks.STONE);
        helper.setBlock(slime.south(), Blocks.STONE);
        var resolver =
                new PistonStructureResolver(
                        helper.getLevel(), helper.absolutePos(BASE), Direction.EAST, false);
        helper.assertTrue(resolver.resolve(), "Side obsidian stays behind");
        var first = helper.absolutePos(slime);
        helper.assertValueEqual(
                resolver.getToPush(),
                List.of(first, first.above(), first.south()),
                "Slime pulls both stones in order and leaves honey");
        helper.assertTrue(resolver.getToDestroy().isEmpty(), "Retraction breaks nothing");
        helper.succeed();
    }
}
