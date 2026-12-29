package taktbench.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.ProbeMixin;
import taktbench.WaveStats;

@ProbeMixin("tnt-waves")
@Mixin(value = ServerExplosion.class, priority = 1100)
abstract class WaveVisibilityMixin {
    @Inject(method = "explode", at = @At("HEAD"))
    private void countBlast(CallbackInfoReturnable<Integer> callback) {
        WaveStats.blast();
    }

    // Count the input before Takt can skip the call
    @ModifyArg(
            method = "hurtEntities",
            index = 1,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/ServerExplosion;getSeenPercent(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)F"))
    private Entity takt$mirrorTarget(Entity target) {
        if (target.getClass() == PrimedTnt.class) WaveStats.target();
        return target;
    }

    @Inject(method = "getSeenPercent", at = @At("HEAD"))
    private static void countTrace(
            Vec3 center, Entity target, CallbackInfoReturnable<Float> callback) {
        if (target.getClass() == PrimedTnt.class) WaveStats.trace();
    }
}
