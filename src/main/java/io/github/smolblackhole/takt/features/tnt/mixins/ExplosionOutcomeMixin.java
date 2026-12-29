package io.github.smolblackhole.takt.features.tnt.mixins;

import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.TntExplosion;
import java.util.List;
import net.minecraft.world.level.ServerExplosion;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

@Optimization("targets")
@Mixin(ServerExplosion.class)
abstract class ExplosionOutcomeMixin implements TntExplosion.Outcome {
    // ExplosionHooks links this getter only when the Carpet redirect is present
    @Override
    public @Nullable List<?> takt$carpetOutcome() {
        return null;
    }
}
