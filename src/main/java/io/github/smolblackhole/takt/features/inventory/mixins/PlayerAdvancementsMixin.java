package io.github.smolblackhole.takt.features.inventory.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.features.inventory.InventoryListeners;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.advancements.triggers.InventoryChangeTrigger;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerAdvancements.class)
abstract class PlayerAdvancementsMixin {
    @WrapOperation(
            method = "getOrCreateTriggerMapForType",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Object takt$indexInventoryListeners(
            Map<?, ?> maps, Object trigger, Function<?, ?> factory, Operation<Object> original) {
        if (trigger instanceof InventoryChangeTrigger) {
            return original.call(
                    maps,
                    trigger,
                    (Function<Object, InventoryListeners>) ignored -> new InventoryListeners());
        }
        return original.call(maps, trigger, factory);
    }
}
