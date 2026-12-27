package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(PistonStructureResolver.class)
abstract class PistonStructureResolverMixin {
    @Unique @Nullable private BlockState takt$branchCenter;

    // Both loops test the current position's state immediately before starting its branch
    @ModifyArg(
            method = {"resolve", "addBlockLine"},
            slice =
                    @Slice(
                            from =
                                    @At(
                                            value = "INVOKE",
                                            target = "Ljava/util/List;get(I)Ljava/lang/Object;")),
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/piston/PistonStructureResolver;isSticky(Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 2,
            allow = 2)
    private BlockState takt$prepareBranch(BlockState state) {
        takt$branchCenter = state;
        return state;
    }

    @WrapOperation(
            method = "addBranchingBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
                            ordinal = 0),
            require = 1,
            allow = 1)
    private BlockState takt$takeBranchCenter(
            Level level, BlockPos pos, Operation<BlockState> original) {
        // Consume before a neighboring line can recursively start another branch
        var center = takt$branchCenter;
        takt$branchCenter = null;
        return center != null ? center : original.call(level, pos);
    }

    @WrapOperation(
            method = "addBranchingBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/piston/PistonStructureResolver;canStickToEachOther(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            require = 1,
            allow = 1)
    private boolean takt$skipAirBranch(
            BlockState neighbor, BlockState center, Operation<Boolean> original) {
        // addBlockLine would read the same neighbor again and return immediately for air
        return !neighbor.isAir() && original.call(neighbor, center);
    }
}
