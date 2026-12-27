package taktbench.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.ExplosionSeed;
import taktbench.ProbeMixin;

@ProbeMixin("explosion-seed")
@Mixin(ServerExplosion.class)
abstract class ExplosionSeedMixin {

    @Shadow @Final private ServerLevel level;

    @Inject(method = "explode", at = @At("HEAD"))
    private void taktbench$seedBlast(CallbackInfoReturnable<Integer> callback) {
        ExplosionSeed.seedBlast(level);
    }
}
