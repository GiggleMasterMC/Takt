package io.github.smolblackhole.takt.integrations.lithium.mixins.blockcontacts;

import io.github.smolblackhole.takt.features.blockcontacts.RestingItemBlocks;
import net.caffeinemc.mods.lithium.common.block.BlockCountingSection;
import net.caffeinemc.mods.lithium.common.block.BlockStateFlags;
import net.caffeinemc.mods.lithium.common.entity.LithiumEntityCollisions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LithiumEntityCollisions.class, remap = false)
abstract class LithiumEntityCollisionsMixin {
    @Inject(method = "doesBoxCollideWithBlocks", at = @At("HEAD"), cancellable = true)
    private static void takt$skipClearBlockSweep(
            Level level, Entity entity, AABB query, CallbackInfoReturnable<Boolean> result) {
        if (!(entity instanceof ItemEntity item) || item.level() != level) {
            return;
        }
        var section = RestingItemBlocks.airSection(item, query);
        // Moving pistons have dynamic shapes and count as oversized in Minecraft 26.3
        if (section instanceof BlockCountingSection counts
                && !counts.lithium$mayContainAny(BlockStateFlags.OVERSIZED_SHAPE)) {
            result.setReturnValue(false);
        }
    }
}
