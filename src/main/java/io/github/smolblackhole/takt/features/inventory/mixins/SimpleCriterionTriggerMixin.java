package io.github.smolblackhole.takt.features.inventory.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.inventory.InventoryCheck;
import io.github.smolblackhole.takt.features.inventory.InventoryListeners;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.advancements.triggers.SimpleCriterionTrigger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SimpleCriterionTrigger.class)
abstract class SimpleCriterionTriggerMixin {
    @WrapOperation(
            method = "trigger",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;entrySet()Ljava/util/Set;"))
    private Set<?> takt$selectCandidates(
            Map<?, ?> listeners,
            Operation<Set<?>> original,
            @Local(argsOnly = true) Predicate<?> test) {
        if (listeners instanceof InventoryListeners inventory
                && test instanceof InventoryCheck check) {
            return inventory.candidates(check.item());
        }
        return original.call(listeners);
    }
}
