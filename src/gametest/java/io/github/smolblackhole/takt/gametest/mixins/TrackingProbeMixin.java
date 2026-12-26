package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.entitytracking.TrackingSection;
import io.github.smolblackhole.takt.gametest.tracking.EntityTrackingTests;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TrackingSection.class)
abstract class TrackingProbeMixin {
    @Inject(method = "contains", at = @At("RETURN"))
    private static void taktTest$observeReuse(
            SectionPos tracked, BlockPos pos, CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValueZ()) {
            EntityTrackingTests.onReuse(pos);
        }
    }
}
