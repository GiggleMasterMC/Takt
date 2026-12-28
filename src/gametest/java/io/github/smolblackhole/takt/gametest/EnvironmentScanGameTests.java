package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.environmentscan.VerticalScan;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.status.ChunkPyramid;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.blockpredicates.AllOfPredicate;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.placement.EnvironmentScanPlacement;
import net.minecraft.world.level.levelgen.placement.PlacementContext;

public final class EnvironmentScanGameTests {
    @GameTest
    public void checkBothEndsOfVerticalScans(GameTestHelper helper) {
        var base = new BlockPos(2, 1, 2);
        for (var direction : List.of(Direction.UP, Direction.DOWN)) {
            var start = direction == Direction.UP ? base : base.above(3);
            for (int step = 0; step < 3; step++) {
                helper.setBlock(start.relative(direction, step), Blocks.STONE);
            }
            helper.setBlock(start.relative(direction, 3), Blocks.DIRT);
            var pair =
                    BlockPredicate.allOf(
                            BlockPredicate.matchesBlocks(Blocks.STONE),
                            BlockPredicate.matchesBlocks(direction, Blocks.DIRT));
            var pos = helper.absolutePos(start);
            check(helper, pos, EnvironmentScanPlacement.scanningFor(direction, pair, 1), List.of());
            check(
                    helper,
                    pos,
                    EnvironmentScanPlacement.scanningFor(direction, pair, 2),
                    List.of(pos.relative(direction, 2)));
            var triple =
                    BlockPredicate.allOf(
                            BlockPredicate.matchesBlocks(Blocks.STONE),
                            BlockPredicate.matchesBlocks(direction, Blocks.STONE),
                            BlockPredicate.matchesBlocks(
                                    direction.getUnitVec3i().multiply(2), List.of(Blocks.DIRT)));
            check(
                    helper,
                    pos,
                    EnvironmentScanPlacement.scanningFor(direction, triple, 2),
                    List.of(pos.relative(direction)));
            helper.setBlock(start.relative(direction, 2).east(), Blocks.GOLD_BLOCK);
            // Read the next chunk even when the test happens to start in the middle of a chunk
            var offset = Direction.EAST.getUnitVec3i().multiply(SectionPos.SECTION_SIZE);
            var neighbor = pos.relative(direction, 2).offset(offset);
            var block = helper.getLevel().getBlockState(neighbor).getBlock();
            var side =
                    BlockPredicate.allOf(
                            BlockPredicate.matchesBlocks(Blocks.STONE),
                            BlockPredicate.matchesBlocks(direction, Blocks.DIRT),
                            BlockPredicate.matchesBlocks(Direction.EAST, Blocks.GOLD_BLOCK),
                            BlockPredicate.matchesBlocks(offset, List.of(block)));
            check(
                    helper,
                    pos,
                    EnvironmentScanPlacement.scanningFor(direction, side, 2),
                    List.of(pos.relative(direction, 2)));
        }
        helper.succeed();
    }

    @GameTest
    public void recheckSideBlocksAfterRepeatedPairs(GameTestHelper helper) {
        var base = new BlockPos(2, 1, 2);
        for (var direction : List.of(Direction.UP, Direction.DOWN)) {
            var start = direction == Direction.UP ? base : base.above(3);
            for (int step = 0; step < 4; step++) {
                helper.setBlock(
                        start.relative(direction, step),
                        step % 2 == 0 ? Blocks.STONE : Blocks.DIRT);
            }
            var target =
                    BlockPredicate.allOf(
                            BlockPredicate.matchesBlocks(Blocks.STONE),
                            BlockPredicate.matchesBlocks(direction, Blocks.DIRT),
                            BlockPredicate.matchesBlocks(Direction.EAST, Blocks.GOLD_BLOCK));
            var scan = EnvironmentScanPlacement.scanningFor(direction, target, 2);
            var pos = helper.absolutePos(start);
            helper.setBlock(start.east(), Blocks.AIR);
            helper.setBlock(start.relative(direction, 2).east(), Blocks.GOLD_BLOCK);
            check(helper, pos, scan, List.of(pos.relative(direction, 2)));

            helper.setBlock(start.east(), Blocks.GOLD_BLOCK);
            check(helper, pos, scan, List.of(pos));
        }
        helper.succeed();
    }

    private static void check(
            GameTestHelper helper,
            BlockPos start,
            EnvironmentScanPlacement scan,
            List<BlockPos> expected) {
        var level = helper.getLevel();
        var context =
                new PlacementContext(
                        level, level.getChunkSource().getGenerator(), Optional.empty());
        var placed = new ArrayList<BlockPos>();
        var random = RandomSource.create(123);
        scan.modify(context, random, start, placed::add);
        helper.assertValueEqual(placed, expected, "Original placement");
        helper.assertValueEqual(
                random.nextLong(), RandomSource.create(123).nextLong(), "Next draw");
        if (GameTestPaths.enabled("mixin.environmentscan")) {
            var chunk = level.getChunkAt(start);
            var pos = chunk.getPos();
            var map = level.getChunkSource().chunkMap;
            var holders =
                    StaticCache2D.<GenerationChunkHolder>create(
                            pos.x(),
                            pos.z(),
                            1,
                            (x, z) -> map.getUpdatingChunkIfPresent(ChunkPos.pack(x, z)));
            var step = ChunkPyramid.GENERATION_PYRAMID.getStepTo(ChunkStatus.FEATURES);
            var region = new WorldGenRegion(level, holders, step, chunk);
            helper.assertTrue(region.isWithinWriteZone(start), "Scan must use the chunk path");
            placed.clear();
            helper.assertTrue(
                    VerticalScan.tryPlace(scan, region, start, placed::add),
                    "Expected adjacent scan");
            helper.assertValueEqual(placed, expected, "Optimized placement");
            placed.clear();
            var generation =
                    new PlacementContext(
                            region, level.getChunkSource().getGenerator(), Optional.empty());
            var generationRandom = RandomSource.create(123);
            scan.modify(generation, generationRandom, start, placed::add);
            helper.assertValueEqual(placed, expected, "World generation placement");
            helper.assertValueEqual(
                    generationRandom.nextLong(),
                    RandomSource.create(123).nextLong(),
                    "Next draw after generation");
        }
    }

    @GameTest
    public void leaveOtherPredicatesToMinecraft(GameTestHelper helper) {
        if (GameTestPaths.enabled("mixin.environmentscan")) {
            var here = BlockPredicate.matchesBlocks(Blocks.STONE);
            var ahead = BlockPredicate.matchesBlocks(Direction.UP, Blocks.DIRT);
            var pair = BlockPredicate.allOf(here, ahead);
            var subclass = new AllOfPredicate(List.of(here, ahead)) {};
            var start = helper.absolutePos(new BlockPos(2, 1, 2));
            for (var scan :
                    List.of(
                            EnvironmentScanPlacement.scanningFor(Direction.UP, pair, here, 2),
                            EnvironmentScanPlacement.scanningFor(Direction.DOWN, pair, 2),
                            EnvironmentScanPlacement.scanningFor(Direction.UP, subclass, 2),
                            EnvironmentScanPlacement.scanningFor(
                                    Direction.UP,
                                    BlockPredicate.allOf(here, ahead, BlockPredicate.not(here)),
                                    2))) {
                helper.assertFalse(
                        VerticalScan.tryPlace(
                                scan,
                                helper.getLevel(),
                                start,
                                pos -> helper.fail("Fallback emitted a position")),
                        "Expected vanilla scan");
            }
        }
        helper.succeed();
    }
}
