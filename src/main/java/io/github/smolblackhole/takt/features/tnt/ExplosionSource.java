package io.github.smolblackhole.takt.features.tnt;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.jetbrains.annotations.Nullable;

public final class ExplosionSource {
    private ExplosionSource() {}

    public static boolean isCharge(@Nullable Entity source) {
        return source != null && source.getClass() == PrimedTnt.class;
    }

    public static boolean isStandard(
            ServerExplosion blast,
            @Nullable ExplosionDamageCalculator supplied,
            ExplosionDamageCalculator actual) {
        return supplied == null
                && blast.getClass() == ServerExplosion.class
                && blast.radius() == 4.0F
                && isEntityBasedTnt(blast.getDirectSourceEntity(), actual);
    }

    public static boolean isEntityBasedTnt(
            @Nullable Entity source, ExplosionDamageCalculator calculator) {
        return isCharge(source)
                && calculator.getClass() == EntityBasedExplosionDamageCalculator.class;
    }
}
