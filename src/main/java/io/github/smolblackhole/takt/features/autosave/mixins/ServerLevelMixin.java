package io.github.smolblackhole.takt.features.autosave.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.features.autosave.PlayerAutosaves;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {

    @Shadow
    public abstract MinecraftServer getServer();

    @WrapOperation(
            method = "save",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/level/ServerChunkCache;save(Z)V"))
    private void takt$measureChunkSave(
            ServerChunkCache chunks, boolean flush, Operation<Void> original) {
        var server = getServer();
        if (!server.isSameThread()) {
            original.call(chunks, flush);
            return;
        }
        var autosaves = PlayerAutosaves.forServer(server);
        if (!autosaves.isAtDeadline()) {
            original.call(chunks, flush);
            return;
        }
        long start = System.nanoTime();
        try {
            original.call(chunks, flush);
        } finally {
            autosaves.recordChunks(System.nanoTime() - start);
        }
    }
}
