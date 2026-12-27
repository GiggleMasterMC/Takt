package taktbench.mixin;

import java.util.ArrayDeque;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.MovementQueue;

@Mixin(Entity.class)
abstract class MovementQueueMixin {

    @Shadow
    @Final
    private ArrayDeque<?> movementThisTick;
    @Unique
    private int taktbench$previousCapacity;

    @Inject(method = "addMovementThisTick", at = @At("RETURN"))
    private void taktbench$recordMovement(CallbackInfo info) {
        if (!MovementQueue.ENABLED) {
            return;
        }
        // Track the backing array across clears and warm-up. The first add establishes the baseline
        int capacity = MovementQueue.capacity(movementThisTick);
        boolean grew = taktbench$previousCapacity != 0 && capacity > taktbench$previousCapacity;
        taktbench$previousCapacity = capacity;
        MovementQueue.record(movementThisTick.size(), grew);
    }
}
