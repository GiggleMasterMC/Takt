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

    private enum EarlySave {
        SAVED,
        RETRY_AT_DEADLINE
    }

    private enum Deadline {
        IDLE,
        PLAYERS_PENDING,
        PLAYERS_CLAIMED
    }

    private final IdentityHashMap<ServerPlayer, EarlySave> earlySaves = new IdentityHashMap<>();
    private Deadline deadline = Deadline.IDLE;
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
        if (ticksRemaining <= 1 || ticksRemaining - 1 > players.getPlayerCount()) {
            return;
        }
        // The live list can change order between ticks even when its size stays the same
        for (var player : players.getPlayers()) {
            if (earlySaves.containsKey(player)) {
                continue;
            }
            long start = System.nanoTime();
            playerNbtReplaced = false;
            savePlayer(players, player);
            earlySaves.put(player, earlyResult(player));
            earlyNanos += System.nanoTime() - start;
            earlyAttempts++;
            return;
        }
    }

    public boolean periodicSave(BooleanSupplier saveEverything) {
        deadline = Deadline.PLAYERS_PENDING;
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
            deadline = Deadline.IDLE;
            earlySaves.clear();
            earlyNanos = 0;
            earlyPlayerNbtNanos = 0;
            deadlinePlayerNbtNanos = 0;
            chunkNanos = 0;
        }
    }

    public void savePlayers(PlayerList players) {
        if (deadline != Deadline.PLAYERS_PENDING) {
            players.saveAll();
            return;
        }
        // Claim the periodic pass before callbacks can request a manual save
        deadline = Deadline.PLAYERS_CLAIMED;
        for (var player : players.getPlayers()) {
            if (earlySaves.get(player) == EarlySave.SAVED) {
                continue;
            }
            savePlayer(players, player);
            deadlineAttempts++;
        }
    }

    public AutosaveStats stats() {
        return new AutosaveStats(cycles, earlyAttempts, deadlineAttempts, last, slowestDeadline);
    }

    public boolean isSavingPlayer(Player player) {
        return savingPlayer == player;
    }

    public boolean isSavingPlayerEarly(Player player) {
        return !isAtDeadline() && isSavingPlayer(player);
    }

    public void playerNbtReplaced() {
        playerNbtReplaced = true;
    }

    public void recordPlayerNbt(long nanos) {
        if (isAtDeadline()) {
            deadlinePlayerNbtNanos += nanos;
        } else {
            earlyPlayerNbtNanos += nanos;
        }
    }

    public boolean isAtDeadline() {
        return deadline != Deadline.IDLE;
    }

    public void recordChunks(long nanos) {
        chunkNanos += nanos;
    }

    private EarlySave earlyResult(ServerPlayer player) {
        if (!playerNbtReplaced
                || ((JsonSaveResult) player.getStats()).takt$saveFailed()
                || ((JsonSaveResult) player.getAdvancements()).takt$saveFailed()) {
            return EarlySave.RETRY_AT_DEADLINE;
        }
        return EarlySave.SAVED;
    }

    private void savePlayer(PlayerList players, ServerPlayer player) {
        savingPlayer = player;
        try {
            ((PlayerListInvoker) players).takt$savePlayer(player);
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
