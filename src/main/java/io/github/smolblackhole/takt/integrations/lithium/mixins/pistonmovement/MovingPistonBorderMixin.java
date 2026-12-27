package io.github.smolblackhole.takt.integrations.lithium.mixins.pistonmovement;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

@Mixin(
        targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity",
        priority = 1100)
abstract class MovingPistonBorderMixin {
    @Shadow @Final private BlockEntity blockEntity;

    // Without a cached result Lithium checks the live border and still enforces chunk readiness
    @WrapWithCondition(
            method = "isInsideWorldBorder",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/chunk/LevelChunk$BoundTickingBlockEntity;startWorldBorderCaching()V"),
            require = 0,
            allow = 1,
            remap = false)
    private boolean takt$shouldCacheBorder(@Coerce Object ticker) {
        return blockEntity.getClass() != PistonMovingBlockEntity.class;
    }
}
