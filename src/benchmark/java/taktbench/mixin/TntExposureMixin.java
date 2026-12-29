package taktbench.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.ProbeMixin;
import taktbench.WaveStats;

@ProbeMixin("tnt-waves")
@Pseudo
@Mixin(targets = "io.github.smolblackhole.takt.features.tnt.TntExplosion", remap = false)
abstract class TntExposureMixin {
    @Inject(method = "exposure", at = @At("HEAD"))
    private void countTarget(Entity target, CallbackInfoReturnable<Float> callback) {
        if (target.getClass() == PrimedTnt.class) WaveStats.target();
    }
}
