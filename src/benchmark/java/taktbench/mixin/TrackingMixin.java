package taktbench.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import java.util.Set;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.entities.TrackingScenario;

@ProbeMixin("tracking")
@Pseudo
@Mixin(targets = "com.ishland.vmp.common.playerwatching.NearbyEntityTracking", remap = false)
abstract class TrackingMixin {
    @Inject(
            method = "tickStaging",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/util/Objects;equals(Ljava/lang/Object;Ljava/lang/Object;)Z"))
    private void taktbench$staged(
            CallbackInfo info, @Local Entity entity, @Local(ordinal = 1) SectionPos current) {
        TrackingScenario.staged(entity, current);
    }

    @Inject(method = "handleTracker", at = @At("HEAD"))
    private void taktbench$handled(
            ServerPlayer player, boolean moved, @Coerce Object tracker, CallbackInfo info) {
        TrackingScenario.handled(((TrackerAccessor) tracker).taktbench$entity());
    }

    @WrapOperation(
            method = "tick0",
            at = @At(value = "INVOKE", target = "Ljava/util/Set;contains(Ljava/lang/Object;)Z"))
    private boolean taktbench$retained(
            Set<?> inRange, Object tracker, Operation<Boolean> original) {
        boolean retained = original.call(inRange, tracker);
        TrackingScenario.firstPass(retained);
        return retained;
    }

    @WrapOperation(
            method = "tick0",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lit/unimi/dsi/fastutil/objects/ReferenceLinkedOpenHashSet;contains(Ljava/lang/Object;)Z"))
    private boolean taktbench$known(
            ReferenceLinkedOpenHashSet<?> tracked, Object tracker, Operation<Boolean> original) {
        boolean known = original.call(tracked, tracker);
        TrackingScenario.secondPass(known);
        return known;
    }
}
