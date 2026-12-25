package io.github.smolblackhole.takt.features.spawning.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.Biome;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(NaturalSpawner.class)
abstract class NaturalSpawnerMixin {

    @WrapOperation(
            method = "getRandomSpawnMobAt",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"),
            require = 0)
    @Nullable
    private static Holder<Biome> takt$lookupWaterAmbientBiome(
            ServerLevel level,
            BlockPos pos,
            Operation<Holder<Biome>> original,
            @Local(argsOnly = true) MobCategory category) {
        // Vanilla only reads this local inside the WATER_AMBIENT check
        if (category != MobCategory.WATER_AMBIENT) {
            return null;
        }
        return original.call(level, pos);
    }
}
