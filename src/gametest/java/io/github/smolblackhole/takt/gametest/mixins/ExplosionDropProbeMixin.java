package io.github.smolblackhole.takt.gametest.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import java.util.ArrayList;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ServerExplosion.class, priority = 1100)
abstract class ExplosionDropProbeMixin {
    @ModifyExpressionValue(
            method = "interactWithBlocks",
            at = @At(value = "NEW", target = "()Ljava/util/ArrayList;", remap = false))
    private ArrayList<?> taktTest$supplyCollector(ArrayList<?> original) {
        return GameTestPaths.suppliedDrops == null ? original : GameTestPaths.suppliedDrops;
    }
}
