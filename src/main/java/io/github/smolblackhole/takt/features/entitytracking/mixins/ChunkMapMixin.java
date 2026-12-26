package io.github.smolblackhole.takt.features.entitytracking.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.entitytracking.TrackingSection;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.entity.EntityAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ChunkMap.class, priority = 1100)
abstract class ChunkMapMixin {

    // VMP can replace this loop with NearbyEntityTracking
    @WrapOperation(
            method = "tick()V",
            require = 0,
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/SectionPos;of(Lnet/minecraft/world/level/entity/EntityAccess;)Lnet/minecraft/core/SectionPos;"))
    private SectionPos takt$reuseTrackedSection(
            EntityAccess entity, Operation<SectionPos> original, @Local SectionPos tracked) {
        return TrackingSection.contains(tracked, entity.blockPosition())
                ? tracked
                : original.call(entity);
    }
}
