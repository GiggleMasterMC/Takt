package io.github.smolblackhole.takt.integrations.lithium.mixins.tnt.stacks;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.tnt.TntFloor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = Entity.class, priority = 1100)
abstract class LithiumTntFloorMixin {
    @ModifyArg(
            method = "lithium$CollideMovement",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/caffeinemc/mods/lithium/common/entity/movement/ChunkAwareBlockCollisionSweeperVoxelShape;<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Z)V"),
            index = 2,
            require = 0,
            allow = 1,
            remap = false)
    private static AABB takt$limitBlockSweep(
            AABB query,
            @Local(argsOnly = true) Entity entity,
            @Local(argsOnly = true) AABB start,
            @Local(argsOnly = true) Level level) {
        return TntFloor.blockSweep(entity, start, level, query);
    }
}
