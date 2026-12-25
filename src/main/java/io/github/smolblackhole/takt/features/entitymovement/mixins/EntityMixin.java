package io.github.smolblackhole.takt.features.entitymovement.mixins;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Entity.class)
abstract class EntityMixin {

    @Unique private static final int INITIAL_MOVEMENT_RECORDS = 10;

    @ModifyArg(
            method = "<init>",
            at = @At(value = "INVOKE", target = "Ljava/util/ArrayDeque;<init>(I)V"),
            require = 1,
            allow = 1)
    private int takt$initialMovementCapacity(int capacity) {
        // The deque grows when needed and addMovementThisTick still enforces the limit
        return INITIAL_MOVEMENT_RECORDS;
    }
}
