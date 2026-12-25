package io.github.smolblackhole.takt.features.inventory.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.inventory.InventoryCheck;
import java.util.function.Predicate;
import net.minecraft.advancements.triggers.InventoryChangeTrigger;
import net.minecraft.advancements.triggers.InventoryChangeTrigger.TriggerInstance;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(InventoryChangeTrigger.class)
abstract class InventoryChangeTriggerMixin {
    @ModifyArg(
            method =
                    "trigger(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/entity/player/Inventory;Lnet/minecraft/world/item/ItemStack;III)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/advancements/triggers/InventoryChangeTrigger;trigger(Lnet/minecraft/server/level/ServerPlayer;Ljava/util/function/Predicate;)V"),
            index = 1)
    private Predicate<TriggerInstance> takt$identifyItem(
            Predicate<TriggerInstance> test, @Local(argsOnly = true) ItemStack stack) {
        return new InventoryCheck(stack.typeHolder(), test);
    }
}
