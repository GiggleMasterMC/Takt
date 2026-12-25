package io.github.smolblackhole.takt.gametest;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.Vec3;

public final class TransportStressGameTests {
    private static final int GRID_SIZE = 4;
    private static final int REGION_SIZE = 16;
    private static final int LANES_PER_REGION = 4;
    private static final int FLOCK_SIZE = 5;
    private static final int MOB_COUNT = GRID_SIZE * GRID_SIZE * FLOCK_SIZE * FLOCK_SIZE;

    @GameTest(structure = "takt_gametest:transport_stress", maxTicks = 300)
    public void independentWaterChannelsDeliverEveryStackAmongTickingMobs(GameTestHelper helper) {
        var lanes = new ArrayList<Lane>();
        for (int x = 0; x < GRID_SIZE; x++) {
            for (int z = 0; z < GRID_SIZE; z++) {
                var origin = new BlockPos(x * REGION_SIZE, 0, z * REGION_SIZE);
                buildRegion(helper, origin, lanes);
            }
        }

        helper.startSequence()
                .thenWaitUntil(() -> expectWater(helper, lanes))
                .thenExecute(() -> releaseStacks(helper, lanes))
                .thenWaitUntil(() -> expectDelivery(helper, lanes))
                .thenSucceed();
    }

    private static void buildRegion(GameTestHelper helper, BlockPos origin, List<Lane> lanes) {
        for (int row = 0; row < LANES_PER_REGION; row++) {
            var source = origin.offset(1, 2, 1 + row * 4);
            var end = source.east(5);
            IceChannel.buildEastbound(helper, source, end.getX(), Blocks.STONE);
            helper.setBlock(source.north(), Blocks.STONE);
            helper.setBlock(end.below(), Blocks.HOPPER);
            helper.setBlock(source, Blocks.WATER);
            lanes.add(new Lane(source, end, lanes.size() + 1));
        }

        for (int x = 0; x < FLOCK_SIZE; x++) {
            for (int z = 0; z < FLOCK_SIZE; z++) {
                var feet = origin.offset(9 + x, 2, 5 + z);
                helper.setBlock(feet.below(), Blocks.STONE);
                helper.spawnWithNoFreeWill(EntityTypes.CHICKEN, feet);
            }
        }
    }

    private static void expectWater(GameTestHelper helper, List<Lane> lanes) {
        for (var lane : lanes) {
            helper.assertTrue(
                    helper.getBlockState(lane.end()).getFluidState().is(FluidTags.WATER),
                    "Water reached the hopper at " + lane.end());
        }
    }

    private static void releaseStacks(GameTestHelper helper, List<Lane> lanes) {
        helper.assertEntitiesPresent(EntityTypes.CHICKEN, MOB_COUNT);
        for (var lane : lanes) {
            var start = Vec3.atLowerCornerOf(lane.source()).add(0.75, 0.125, 0.5);
            IceChannel.dropNetherrack(helper, start, lane.count());
        }
    }

    private static void expectDelivery(GameTestHelper helper, List<Lane> lanes) {
        for (var lane : lanes) {
            var hopper = helper.getBlockEntity(lane.end().below(), HopperBlockEntity.class);
            helper.assertValueEqual(
                    hopper.countItem(Items.NETHERRACK),
                    lane.count(),
                    "Expected the original stack at " + lane.end());
        }
        helper.assertEntityNotPresent(EntityTypes.ITEM);
        helper.assertEntitiesPresent(EntityTypes.CHICKEN, MOB_COUNT);
    }

    private record Lane(BlockPos source, BlockPos end, int count) {}
}
