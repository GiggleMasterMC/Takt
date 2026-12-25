package io.github.smolblackhole.takt.rules.netherfarm.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.rules.netherfarm.FarmSpawns;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(NaturalSpawner.class)
abstract class NaturalSpawnerMixin {
    @WrapOperation(
            method =
                    "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;"
                            + "Lnet/minecraft/server/level/ServerLevel;"
                            + "Lnet/minecraft/world/level/chunk/ChunkAccess;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;"
                            + "Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/NaturalSpawner;isRightDistanceToPlayerAndSpawnPoint(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos$MutableBlockPos;D)Z"))
    private static boolean takt$allowFarmSpawn(
            ServerLevel level,
            ChunkAccess chunk,
            BlockPos.MutableBlockPos pos,
            double distanceSquared,
            Operation<Boolean> original,
            @Local(argsOnly = true) MobCategory category,
            @Local Player nearest) {
        if (!original.call(level, chunk, pos, distanceSquared)) {
            return false;
        }
        if (category != MobCategory.MONSTER) {
            return true;
        }
        var farms = ((FarmSpawns.Source) level).takt$farmSpawns();
        return !farms.blocks(level, pos, nearest, distanceSquared, level.players());
    }
}
