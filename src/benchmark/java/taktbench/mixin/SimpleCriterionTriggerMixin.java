package taktbench.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.triggers.InventoryChangeTrigger;
import net.minecraft.advancements.triggers.SimpleCriterionTrigger;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import taktbench.ProbeMixin;
import taktbench.players.InventoryScenario;

@ProbeMixin("inventory")
@Mixin(SimpleCriterionTrigger.class)
abstract class SimpleCriterionTriggerMixin {
    @WrapOperation(
            method = "trigger",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/PlayerAdvancements;award(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z"))
    private boolean taktbench$awarded(
            PlayerAdvancements advancements,
            AdvancementHolder holder,
            String criterion,
            Operation<Boolean> original,
            @Local(argsOnly = true) ServerPlayer player) {
        boolean granted = original.call(advancements, holder, criterion);
        if (granted && (Object) this instanceof InventoryChangeTrigger) {
            InventoryScenario.awarded(player, holder, criterion);
        }
        return granted;
    }
}
