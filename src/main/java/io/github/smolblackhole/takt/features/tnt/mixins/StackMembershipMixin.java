package io.github.smolblackhole.takt.features.tnt.mixins;

import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.TntStack;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Optimization("stacks")
@Mixin(PrimedTnt.class)
abstract class StackMembershipMixin implements TntStack.Member {
    @Unique private TntStack takt$stack;

    @Override
    public void takt$joinStack(TntStack stack) {
        takt$leaveStack();
        takt$stack = stack;
    }

    @Override
    public void takt$leaveStack() {
        if (takt$stack != null) {
            takt$stack.detach();
            takt$stack = null;
        }
    }
}
