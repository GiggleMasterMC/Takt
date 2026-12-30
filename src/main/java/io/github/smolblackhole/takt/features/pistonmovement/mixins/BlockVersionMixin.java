package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import io.github.smolblackhole.takt.features.pistonmovement.PistonSweep;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunkSection.class)
abstract class BlockVersionMixin implements PistonSweep.Section {
    @Unique private int takt$version;

    @Override
    public int takt$blockVersion() {
        return takt$version;
    }

    @Inject(
            method =
                    "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"))
    private void takt$invalidateSweep(CallbackInfoReturnable<BlockState> cir) {
        ++takt$version;
    }
}
