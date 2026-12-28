package io.github.smolblackhole.takt.features.explosionstacks.mixins;

import io.github.smolblackhole.takt.features.explosionstacks.TntStack;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(PrimedTnt.class)
abstract class PrimedTntMixin implements TntStack.Member {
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
