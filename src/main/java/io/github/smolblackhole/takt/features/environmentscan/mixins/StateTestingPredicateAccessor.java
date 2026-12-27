package io.github.smolblackhole.takt.features.environmentscan.mixins;

import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.StateTestingPredicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(StateTestingPredicate.class)
public interface StateTestingPredicateAccessor {
    @Accessor("offset")
    Vec3i takt$offset();

    @Invoker("test")
    boolean takt$matches(BlockState state);
}
