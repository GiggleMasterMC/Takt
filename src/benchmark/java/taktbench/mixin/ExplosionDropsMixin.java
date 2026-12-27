package taktbench.mixin;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.tnt.DropStats;

@ProbeMixin("explosion-drops")
@Mixin(ServerExplosion.class)
abstract class ExplosionDropsMixin {
    @Inject(method = "interactWithBlocks", at = @At("HEAD"))
    private void beginDrops(List<BlockPos> positions, CallbackInfo info) {
        DropStats.begin(positions.size());
    }

    @Inject(method = "addOrAppendStack", at = @At("HEAD"))
    private static void beginCollect(CallbackInfo info) {
        DropStats.startPhase(DropStats.Phase.COLLECT);
    }

    @Inject(method = "addOrAppendStack", at = @At("RETURN"))
    private static void endCollect(CallbackInfo info) {
        DropStats.finishPhase(DropStats.Phase.COLLECT);
    }

    @Inject(
            method = "interactWithBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/Block;popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V"))
    private void beginSpawn(CallbackInfo info) {
        DropStats.startPhase(DropStats.Phase.SPAWN);
    }

    @Inject(
            method = "interactWithBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/Block;popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V",
                            shift = At.Shift.AFTER))
    private void endSpawn(CallbackInfo info) {
        DropStats.finishPhase(DropStats.Phase.SPAWN);
    }

    @Inject(method = "interactWithBlocks", at = @At("RETURN"))
    private void endDrops(CallbackInfo info) {
        DropStats.end();
    }
}
