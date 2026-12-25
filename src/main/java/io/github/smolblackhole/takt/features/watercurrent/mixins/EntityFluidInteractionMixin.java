package io.github.smolblackhole.takt.features.watercurrent.mixins;

import io.github.smolblackhole.takt.features.watercurrent.WaterCurrent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EntityFluidInteraction.class)
abstract class EntityFluidInteractionMixin {
    @Redirect(
            method = "update",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/material/FluidState;getFlow(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 takt$readItemCurrent(
            FluidState state, BlockGetter world, BlockPos pos, Entity entity, boolean skipCurrent) {
        if (entity instanceof ItemEntity && world instanceof ServerLevel level) {
            var current = WaterCurrent.straight(level, pos, state);
            if (current != null) {
                return current;
            }
        }
        return state.getFlow(world, pos);
    }
}
