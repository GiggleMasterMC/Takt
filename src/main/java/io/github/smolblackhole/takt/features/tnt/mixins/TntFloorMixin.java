package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.TntFloor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Optimization("stacks")
@Mixin(value = Entity.class, priority = 1100)
abstract class TntFloorMixin {
    @ModifyExpressionValue(
            method =
                    "collideBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/phys/AABB;expandTowards(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/AABB;"),
            require = 0,
            allow = 1)
    private static AABB takt$limitBlockSweep(
            AABB query, Entity entity, Vec3 movement, AABB start, Level level) {
        var limited = TntFloor.blockSweep(entity, start, level, query);
        // Vanilla uses this box for the border check too. Lithium keeps the two queries separate
        if (limited != query && level.getWorldBorder().isInsideCloseToBorder(entity, query))
            return query;
        return limited;
    }
}
