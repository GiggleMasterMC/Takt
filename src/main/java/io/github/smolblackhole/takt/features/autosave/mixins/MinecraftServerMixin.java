package io.github.smolblackhole.takt.features.autosave.mixins;

import io.github.smolblackhole.takt.features.autosave.PlayerAutosaves;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class MinecraftServerMixin implements PlayerAutosaves.Source {

    @Shadow private int ticksUntilAutosave;

    @Shadow
    public abstract PlayerList getPlayerList();

    @Unique private final PlayerAutosaves takt$autosaves = new PlayerAutosaves();

    @Override
    public PlayerAutosaves takt$playerAutosaves() {
        return takt$autosaves;
    }

    @Inject(
            method = "tickServer",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/server/MinecraftServer;ticksUntilAutosave:I",
                            ordinal = 0))
    private void takt$saveOnePlayerBeforeAutosave(CallbackInfo info) {
        takt$autosaves.beforeDeadline(getPlayerList(), ticksUntilAutosave);
    }

    @Redirect(
            method = "autoSave",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/MinecraftServer;saveEverything(ZZZ)Z"))
    private boolean takt$finishPeriodicSave(
            MinecraftServer server, boolean suppressLogs, boolean flush, boolean force) {
        return takt$autosaves.periodicSave(() -> server.saveEverything(suppressLogs, flush, force));
    }

    @Redirect(
            method = "saveEverything",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/players/PlayerList;saveAll()V"))
    private void takt$savePlayers(PlayerList players) {
        takt$autosaves.savePlayers(players);
    }
}
