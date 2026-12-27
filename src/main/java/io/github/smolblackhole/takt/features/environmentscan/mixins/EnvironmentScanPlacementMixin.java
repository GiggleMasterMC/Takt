package io.github.smolblackhole.takt.features.environmentscan.mixins;

import io.github.smolblackhole.takt.features.environmentscan.VerticalScan;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.EnvironmentScanPlacement;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnvironmentScanPlacement.class)
abstract class EnvironmentScanPlacementMixin {
    @Inject(method = "modify", at = @At("HEAD"), cancellable = true)
    private void takt$scanAdjacentBlocks(
            PlacementContext context,
            RandomSource random,
            BlockPos start,
            Consumer<BlockPos> output,
            CallbackInfo ci) {
        var level = context.getLevel();
        if (level.getClass() == WorldGenRegion.class
                && VerticalScan.tryPlace(
                        (EnvironmentScanPlacement) (Object) this, level, start, output)) {
            ci.cancel();
        }
    }
}
