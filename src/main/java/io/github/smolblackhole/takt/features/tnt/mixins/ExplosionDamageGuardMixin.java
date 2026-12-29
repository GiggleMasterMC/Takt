package io.github.smolblackhole.takt.features.tnt.mixins;

import io.github.smolblackhole.takt.config.Optimization;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.ExplosionDamageCalculator;
import org.spongepowered.asm.mixin.Mixin;

// Inspect the installed methods in postApply, before any explosion can use them
@Optimization("damage")
@Mixin(
        value = {
            Entity.class,
            PrimedTnt.class,
            ExplosionDamageCalculator.class,
            EntityBasedExplosionDamageCalculator.class
        },
        priority = 350)
abstract class ExplosionDamageGuardMixin {}
