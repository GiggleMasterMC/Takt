package io.github.smolblackhole.takt.features.tnt.mixins;

import io.github.smolblackhole.takt.config.Optimization;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Optimization("rays")
@Mixin(EntityBasedExplosionDamageCalculator.class)
public interface ExplosionSourceAccessor {
    @Accessor("source")
    Entity takt$source();
}
