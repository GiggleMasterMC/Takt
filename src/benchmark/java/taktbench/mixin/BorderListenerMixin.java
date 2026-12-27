package taktbench.mixin;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.pistons.FarmStats;

@ProbeMixin("piston-movement")
@Mixin(
        targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity",
        priority = 1100)
abstract class BorderListenerMixin {
    @Shadow @Final private BlockEntity blockEntity;

    @Inject(
            method = "startWorldBorderCaching",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/border/WorldBorder;addListener(Lnet/minecraft/world/level/border/BorderChangeListener;)V"),
            require = 0,
            remap = false)
    private void countListener(CallbackInfo ci) {
        FarmStats.registered(blockEntity.getClass() == PistonMovingBlockEntity.class);
    }
}
