package io.github.smolblackhole.takt.features.autosave.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.features.autosave.PlayerAutosaves;
import io.github.smolblackhole.takt.features.autosave.PlayerNbtWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(PlayerDataStorage.class)
abstract class PlayerDataStorageMixin {

    @WrapMethod(method = "save")
    private void takt$measurePlayerNbt(Player player, Operation<Void> original) {
        var autosaves = takt$serverThreadAutosaves(player);
        if (autosaves == null || !autosaves.isSavingPlayer(player)) {
            original.call(player);
            return;
        }
        long start = System.nanoTime();
        try {
            original.call(player);
        } finally {
            autosaves.recordPlayerNbt(System.nanoTime() - start);
        }
    }

    @Redirect(
            method = "save",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/nbt/NbtIo;writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V"),
            require = 1,
            allow = 1)
    private void takt$writePlayerNbt(CompoundTag tag, Path temporary) throws IOException {
        try {
            PlayerNbtWriter.write(tag, temporary);
        } catch (IOException failure) {
            takt$discardFailedWrite(temporary, failure);
            throw failure;
        }
    }

    @Unique
    private static void takt$discardFailedWrite(Path temporary, IOException failure) {
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
        }
    }

    @WrapOperation(
            method = "save",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/util/Util;safeReplaceFile(Ljava/nio/file/Path;Ljava/nio/file/Path;Ljava/nio/file/Path;)V"))
    private void takt$checkPlayerNbtReplacement(
            Path current, Path temporary, Path backup, Operation<Void> original, Player player) {
        var autosaves = takt$serverThreadAutosaves(player);
        if (autosaves == null || !autosaves.isSavingPlayerEarly(player)) {
            original.call(current, temporary, backup);
            return;
        }
        // Use the same backup rotation as safeReplaceFile and retain its success result
        if (Util.safeReplaceOrMoveFile(current, temporary, backup, false)) {
            autosaves.playerNbtReplaced();
        }
    }

    @Unique
    private static PlayerAutosaves takt$serverThreadAutosaves(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            var server = serverPlayer.level().getServer();
            if (server.isSameThread()) {
                return PlayerAutosaves.forServer(server);
            }
        }
        return null;
    }
}
