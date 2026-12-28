package io.github.smolblackhole.takt.features.tnt.mixins;

import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.DropList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Optimization("drops")
@Mixin(targets = "net.minecraft.world.level.ServerExplosion$StackCollector")
abstract class DropMergeMixin implements DropList.Entry {
    @Unique private static final int MAX_COMBINED_DROPS = 16;
    @Shadow private ItemStack stack;

    @Override
    public boolean takt$isFull() {
        return stack.getCount() == MAX_COMBINED_DROPS;
    }

    @Inject(method = "tryMerge", at = @At("HEAD"), cancellable = true)
    private void takt$skipFullStack(ItemStack incoming, CallbackInfo callback) {
        // ServerExplosion caps combined stacks at 16 even when the item stacks to 64
        if (takt$isFull()) {
            callback.cancel();
        }
    }
}
