package io.github.smolblackhole.takt.features.tnt.mixins;

import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.TntBlastBox;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Optimization("stacks")
@Mixin(ServerExplosion.class)
abstract class StackBoundsMixin {
    @Shadow @Final private Entity source;

    @Redirect(
            method = "hurtEntities",
            at = @At(value = "NEW", target = "(DDDDDD)Lnet/minecraft/world/phys/AABB;"),
            require = 0,
            allow = 1)
    private AABB takt$createBlastBox(
            double x0, double y0, double z0, double x1, double y1, double z1) {
        if (source != null && source.getClass() == PrimedTnt.class) {
            return new TntBlastBox(x0, y0, z0, x1, y1, z1);
        }
        return new AABB(x0, y0, z0, x1, y1, z1);
    }
}
