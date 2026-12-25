package io.github.smolblackhole.takt.features.autosave;

import io.github.smolblackhole.takt.features.autosave.mixins.PlayerListInvoker;
import java.util.IdentityHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;

/** Owns the scheduled player saves and counters for one Minecraft server */
public final class PlayerAutosaves {

    private final IdentityHashMap<ServerPlayer, Boolean> earlySaves = new IdentityHashMap<>();
    private boolean periodicSavePending;
    private boolean atDeadline;
    private ServerPlayer savingPlayer;
    private boolean playerNbtReplaced;

    private long cycles;
    private long earlyAttempts;
    private long deadlineAttempts;
    private long earlyNanos;
    private long earlyPlayerNbtNanos;
    private long deadlinePlayerNbtNanos;
    private long chunkNanos;
    private AutosaveStats.Timing last;
    private AutosaveStats.Timing slowestDeadline;

    public static PlayerAutosaves forServer(MinecraftServer server) {
        return ((Source) server).takt$playerAutosaves();
    }

    public void beforeDeadline(PlayerList players, int ticksRemaining) {
        // The deadline tick also handles the world save and any players missed by this window
        if (ticksRemaining > 1 && ticksRemaining - 1 <= players.getPlayerCount()) {
            earlyAttempts += saveRemainingPlayers(players, true);
        }
    }

    public boolean periodicSave(BooleanSupplier saveEverything) {
        periodicSavePending = true;
        atDeadline = true;
        long start = System.nanoTime();
        try {
            boolean result = saveEverything.getAsBoolean();
            last =
                    new AutosaveStats.Timing(
                            System.nanoTime() - start,
                            deadlinePlayerNbtNanos,
                            chunkNanos,
                            earlyNanos,
                            earlyPlayerNbtNanos);
            if (slowestDeadline == null || last.deadlineNanos() > slowestDeadline.deadlineNanos()) {
                slowestDeadline = last;
            }
            cycles++;
            return result;
        } finally {
            periodicSavePending = false;
            atDeadline = false;
            earlySaves.clear();
            earlyNanos = 0;
            earlyPlayerNbtNanos = 0;
            deadlinePlayerNbtNanos = 0;
            chunkNanos = 0;
        }
    }

    public void savePlayers(PlayerList players) {
        if (periodicSavePending) {
            periodicSavePending = false;
            deadlineAttempts += saveRemainingPlayers(players, false);
        } else {
            players.saveAll();
        }
    }

    public AutosaveStats stats() {
        return new AutosaveStats(cycles, earlyAttempts, deadlineAttempts, last, slowestDeadline);
    }

    public boolean isSavingPlayer(Player player) {
        return savingPlayer == player;
    }

    public boolean isSavingPlayerEarly(Player player) {
        return !atDeadline && isSavingPlayer(player);
    }

    public void playerNbtReplaced() {
        playerNbtReplaced = true;
    }

    public void recordPlayerNbt(long nanos) {
        if (atDeadline) {
            deadlinePlayerNbtNanos += nanos;
        } else {
            earlyPlayerNbtNanos += nanos;
        }
    }

    public boolean isAtDeadline() {
        return atDeadline;
    }

    public void recordChunks(long nanos) {
        chunkNanos += nanos;
    }

    private int saveRemainingPlayers(PlayerList players, boolean early) {
        var invoker = (PlayerListInvoker) players;
        int attempts = 0;
        for (var player : players.getPlayers()) {
            var earlyResult = earlySaves.get(player);
            if (earlyResult == Boolean.TRUE || (early && earlyResult != null)) {
                continue;
            }
            if (early) {
                long start = System.nanoTime();
                earlySaves.put(player, savePlayer(invoker, player));
                earlyNanos += System.nanoTime() - start;
                return 1;
            }
            savePlayer(invoker, player);
            attempts++;
        }
        return attempts;
    }

    private boolean savePlayer(PlayerListInvoker invoker, ServerPlayer player) {
        savingPlayer = player;
        playerNbtReplaced = false;
        try {
            invoker.takt$savePlayer(player);
            return playerNbtReplaced
                    && !((JsonSaveResult) player.getStats()).takt$saveFailed()
                    && !((JsonSaveResult) player.getAdvancements()).takt$saveFailed();
        } finally {
            savingPlayer = null;
        }
    }

    public interface JsonSaveResult {
        boolean takt$saveFailed();
    }

    public interface Source {

        PlayerAutosaves takt$playerAutosaves();
    }
}
