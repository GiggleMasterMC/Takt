package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.ExplosionSource;
import io.github.smolblackhole.takt.features.tnt.TntBlastBox;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Optimization("stacks")
@Mixin(ServerExplosion.class)
abstract class StackBoundsMixin {
    @Shadow @Final private Entity source;

    @ModifyExpressionValue(
            method = "hurtEntities",
            at = @At(value = "NEW", target = "(DDDDDD)Lnet/minecraft/world/phys/AABB;"),
            require = 0,
            allow = 1)
    private AABB takt$markBlastBox(AABB box) {
        return ExplosionSource.isCharge(source) && box.getClass() == AABB.class
                ? new TntBlastBox(box)
                : box;
    }
}
