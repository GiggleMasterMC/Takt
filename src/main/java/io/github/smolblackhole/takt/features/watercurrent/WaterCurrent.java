package io.github.smolblackhole.takt.features.watercurrent;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public final class WaterCurrent {
    private static final Vec3 NORTH = new Vec3(0, 0, -1);
    private static final Vec3 SOUTH = new Vec3(0, 0, 1);
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Vec3 WEST = new Vec3(-1, 0, 0);

    private WaterCurrent() {}

    @Nullable
    public static Vec3 straight(ServerLevel level, BlockPos pos, FluidState state) {
        if (!isWater(state) || state.getValue(FlowingFluid.FALLING)) {
            return null;
        }
        int x = pos.getX() & 15;
        int z = pos.getZ() & 15;
        if (x == 0 || x == 15 || z == 0 || z == 15 || level.isOutsideBuildHeight(pos.getY())) {
            return null;
        }
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return null;
        }
        var section = chunk.getSection(chunk.getSectionIndex(pos.getY()));
        int y = pos.getY() & 15;
        var west = section.getBlockState(x - 1, y, z);
        var east = section.getBlockState(x + 1, y, z);
        var north = section.getBlockState(x, y, z - 1);
        var south = section.getBlockState(x, y, z + 1);
        if (cancels(west, east)) {
            return along(north, south, NORTH, SOUTH);
        }
        return cancels(north, south) ? along(west, east, WEST, EAST) : null;
    }

    private static boolean cancels(BlockState first, BlockState second) {
        if (first != second) {
            return false;
        }
        var fluid = first.getFluidState();
        return isWater(fluid) || (fluid.isEmpty() && first.is(BlockTags.BLOCKS_FLUID_FLOW));
    }

    @Nullable
    private static Vec3 along(BlockState first, BlockState second, Vec3 negative, Vec3 positive) {
        var a = first.getFluidState();
        var b = second.getFluidState();
        if (!isWater(a) || !isWater(b)) {
            return null;
        }
        int difference = a.getAmount() - b.getAmount();
        if (difference == 0) {
            return Vec3.ZERO;
        }
        return difference > 0 ? positive : negative;
    }

    private static boolean isWater(FluidState state) {
        return state.getType() == Fluids.WATER || state.getType() == Fluids.FLOWING_WATER;
    }
}
