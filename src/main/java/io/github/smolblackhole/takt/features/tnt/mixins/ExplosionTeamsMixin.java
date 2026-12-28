package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.config.Optimization;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Optimization(
        value = "teams",
        description = "Skip the target team lookup between primed TNT when the source has no team")
@Mixin(Entity.class)
abstract class ExplosionTeamsMixin {
    @WrapOperation(
            method = "doTeamsAllowDamage",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;getTeam()Lnet/minecraft/world/scores/PlayerTeam;",
                            ordinal = 1))
    private @Nullable PlayerTeam takt$targetTeam(
            Entity target, Operation<PlayerTeam> original, @Local @Nullable Team sourceTeam) {
        // Vanilla ignores the second team when the first is absent. Read the source on every hit
        if (sourceTeam == null
                && target.getClass() == PrimedTnt.class
                && ((Object) this).getClass() == PrimedTnt.class) {
            return null;
        }
        return original.call(target);
    }
}
