package io.github.smolblackhole.takt.gametest.movement;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.PistonFixture;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

public final class PistonStrokeTests {
    private static final int SETTLE_TICKS = 6;

    @GameTest
    public void onlyIdenticalQueuedExtensionsSkipResolution(GameTestHelper test) {
        var base = new BlockPos(2, 2, 2);
        var pos = test.absolutePos(base);
        var area = new BoundingBox(pos);
        var level = test.getLevel();
        var piston = Blocks.STICKY_PISTON;
        int extend = PistonBaseBlock.TRIGGER_EXTEND;
        int east = Direction.EAST.get3DDataValue();
        test.setBlock(
                base, piston.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        test.setBlock(base.east(), Blocks.STONE);
        test.setBlock(base.west(), Blocks.REDSTONE_BLOCK);
        level.clearBlockEvents(area);
        try {
            level.blockEvent(pos, Blocks.PISTON, extend, east);
            level.blockEvent(pos, piston, PistonBaseBlock.TRIGGER_CONTRACT, east);
            level.blockEvent(pos, piston, extend, Direction.UP.get3DDataValue());
            checkExtension(test, pos, 1);
            // Put a different event last so checking just the tail cannot pass
            level.blockEvent(pos, piston, extend, Direction.WEST.get3DDataValue());
            checkExtension(test, pos, GameTestPaths.enabled("mixin.pistonmovement") ? 0 : 1);
        } finally {
            level.clearBlockEvents(area);
        }
        checkExtension(test, pos, 1);
        test.setBlock(base.east(2), Blocks.OBSIDIAN);
        test.startSequence()
                .thenIdle(SETTLE_TICKS)
                .thenExecute(
                        () -> {
                            expect(test, base.east(), Blocks.STONE);
                            expect(test, base.east(2), Blocks.OBSIDIAN);
                            test.assertFalse(
                                    test.getBlockState(base).getValue(PistonBaseBlock.EXTENDED),
                                    "New obstruction blocks the queued stroke");
                            test.setBlock(base.east(2), Blocks.AIR);
                            level.neighborChanged(pos, Blocks.REDSTONE_BLOCK, null);
                        })
                .thenIdle(SETTLE_TICKS)
                .thenExecute(() -> expect(test, base.east(2), Blocks.STONE))
                .thenSucceed();
    }

    @GameTest
    public void movingHeadStopsExtensionBeforeResolution(GameTestHelper test) {
        var base = new BlockPos(2, 2, 2);
        test.setBlock(
                base,
                Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        PistonFixture.placeMovingPiston(test, base.east(), Blocks.STONE.defaultBlockState(), true);
        test.setBlock(base.west(), Blocks.REDSTONE_BLOCK);
        checkExtension(
                test,
                test.absolutePos(base),
                GameTestPaths.enabled("mixin.pistonmovement") ? 0 : 1);
        expect(test, base.east(), Blocks.MOVING_PISTON);
        test.succeed();
    }

    private static void checkExtension(GameTestHelper test, BlockPos pos, int expected) {
        int before = GameTestPaths.pistonResolutions;
        test.getLevel().neighborChanged(pos, Blocks.REDSTONE_BLOCK, null);
        test.assertValueEqual(
                GameTestPaths.pistonResolutions - before, expected, "Extension resolutions");
    }

    @GameTest
    public void unblockingPoweredPistonsRestartsBothAxes(GameTestHelper test) {
        var lanes =
                List.of(
                        new Lane(new BlockPos(2, 2, 1), Direction.EAST, Blocks.PISTON),
                        new Lane(new BlockPos(2, 2, 3), Direction.EAST, Blocks.STICKY_PISTON),
                        new Lane(new BlockPos(2, 2, 5), Direction.UP, Blocks.PISTON),
                        new Lane(new BlockPos(5, 2, 5), Direction.UP, Blocks.STICKY_PISTON));
        for (var lane : lanes) {
            lane.blockAndPower(test);
        }
        test.startSequence()
                .thenIdle(SETTLE_TICKS)
                .thenExecute(() -> lanes.forEach(lane -> lane.checkBlockedAndRelease(test)))
                .thenIdle(SETTLE_TICKS)
                .thenExecute(() -> lanes.forEach(lane -> lane.checkExtendedAndRetract(test)))
                .thenIdle(SETTLE_TICKS)
                .thenExecute(() -> lanes.forEach(lane -> lane.checkReturned(test)))
                .thenSucceed();
    }

    private record Lane(BlockPos base, Direction facing, Block piston) {
        private BlockPos cell(int distance) {
            return base.relative(facing, distance);
        }

        void blockAndPower(GameTestHelper test) {
            test.setBlock(
                    base, piston.defaultBlockState().setValue(PistonBaseBlock.FACING, facing));
            test.setBlock(cell(1), Blocks.STONE);
            test.setBlock(cell(2), Blocks.OBSIDIAN);
            test.setBlock(cell(-1), Blocks.REDSTONE_BLOCK);
        }

        void checkBlockedAndRelease(GameTestHelper test) {
            expect(test, cell(1), Blocks.STONE);
            expect(test, cell(2), Blocks.OBSIDIAN);
            test.setBlock(cell(2), Blocks.AIR);
            // The blocked piston needs a neighbor update after the obstruction is removed
            test.setBlock(base.north(), Blocks.STONE);
        }

        void checkExtendedAndRetract(GameTestHelper test) {
            expect(test, cell(1), Blocks.PISTON_HEAD);
            expect(test, cell(2), Blocks.STONE);
            test.setBlock(cell(-1), Blocks.AIR);
        }

        void checkReturned(GameTestHelper test) {
            boolean sticky = piston == Blocks.STICKY_PISTON;
            expect(test, cell(1), sticky ? Blocks.STONE : Blocks.AIR);
            expect(test, cell(2), sticky ? Blocks.AIR : Blocks.STONE);
            test.assertFalse(
                    test.getBlockState(base).getValue(PistonBaseBlock.EXTENDED), "Piston returned");
        }
    }

    @GameTest(maxTicks = 120)
    public void flyingMachineCarriesBothObserversToTheStop(GameTestHelper test) {
        var rear = new BlockPos(2, 3, 4);
        var front = rear.east().south();
        var stop = rear.east(5);
        test.setBlock(stop, Blocks.OBSIDIAN);
        test.setBlock(
                rear,
                Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        test.setBlock(
                front,
                Blocks.STICKY_PISTON
                        .defaultBlockState()
                        .setValue(PistonBaseBlock.FACING, Direction.WEST));
        // Each observer sits behind its piston, out of reach of the opposite sticky row
        for (var pos : List.of(rear.south(), rear.south().west())) {
            test.setBlock(pos, Blocks.SLIME_BLOCK);
        }
        for (var pos : List.of(front.north(), front.north().east())) {
            test.setBlock(pos, Blocks.HONEY_BLOCK);
        }
        var sensor = Blocks.OBSERVER.defaultBlockState();
        test.setBlock(rear.west(), sensor.setValue(ObserverBlock.FACING, Direction.WEST));
        test.setBlock(front.east(), sensor.setValue(ObserverBlock.FACING, Direction.EAST));
        // Only the first pulse is external. Each moved observer starts the opposite stroke
        test.setBlock(rear.west(2), Blocks.STONE);
        test.startSequence()
                .thenWaitUntil(() -> expect(test, stop.west(3), Blocks.PISTON))
                .thenIdle(12)
                .thenExecute(
                        () -> {
                            expect(test, rear, Blocks.AIR);
                            expect(test, stop, Blocks.OBSIDIAN);
                            expect(test, stop.west(2).south(), Blocks.STICKY_PISTON);
                            expect(test, stop.west(3), Blocks.PISTON);
                            expect(test, stop.west(3).south(), Blocks.SLIME_BLOCK);
                            expect(test, stop.west(4).south(), Blocks.SLIME_BLOCK);
                            expect(test, stop.west(), Blocks.HONEY_BLOCK);
                            expect(test, stop.west(2), Blocks.HONEY_BLOCK);
                            expect(test, stop.west().south(), Blocks.OBSERVER);
                            expect(test, stop.west(4), Blocks.OBSERVER);
                        })
                .thenSucceed();
    }

    private static void expect(GameTestHelper test, BlockPos pos, Block block) {
        test.assertValueEqual(test.getBlockState(pos).getBlock(), block, "Block at " + pos);
    }
}
