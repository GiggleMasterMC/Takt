package taktbench.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import taktbench.TickBench;

@Mixin(ServerExplosion.class)
abstract class ExplosionSeedMixin {

    @Unique
    private static final boolean TNT_SCENARIO = Boolean.getBoolean("taktbench.tnt");
    @Shadow
    @Final
    private ServerLevel level;

    @Inject(method = "explode", at = @At("HEAD"))
    private void taktbench$seedBlast(CallbackInfoReturnable<Integer> callback) {
        if (TNT_SCENARIO) {
            TickBench.seedBlast(level);
        }
    }
}
