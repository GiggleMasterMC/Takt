package io.github.smolblackhole.takt.integrations.vmp.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import java.util.Collections;
import java.util.Iterator;
import java.util.Set;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.entity.EntityAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "com.ishland.vmp.common.playerwatching.NearbyEntityTracking", remap = false)
abstract class NearbyEntityTrackingMixin {
    @WrapOperation(
            method = "tickStaging",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/SectionPos;of(Lnet/minecraft/world/level/entity/EntityAccess;)Lnet/minecraft/core/SectionPos;"))
    private SectionPos takt$reuseTrackedSection(
            EntityAccess entity, Operation<SectionPos> original, @Local SectionPos tracked) {
        if (tracked != null) {
            var pos = entity.blockPosition();
            if (tracked.x() == SectionPos.blockToSectionCoord(pos.getX())
                    && tracked.y() == SectionPos.blockToSectionCoord(pos.getY())
                    && tracked.z() == SectionPos.blockToSectionCoord(pos.getZ())) {
                return tracked;
            }
        }
        return original.call(entity);
    }

    @WrapOperation(
            method = "tick0",
            at = @At(value = "INVOKE", target = "Ljava/util/Set;iterator()Ljava/util/Iterator;"))
    private Iterator<?> takt$findNewTrackers(
            Set<?> inRange,
            Operation<Iterator<?>> original,
            @Local ReferenceLinkedOpenHashSet<?> tracked) {
        // VMP just handled every retained tracker and removed those outside the range
        if (tracked.size() == inRange.size()) {
            return Collections.emptyIterator();
        }
        return original.call(inRange);
    }
}
