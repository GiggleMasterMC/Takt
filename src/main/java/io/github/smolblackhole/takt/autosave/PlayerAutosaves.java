package io.github.smolblackhole.takt.autosave;

import io.github.smolblackhole.takt.mixins.PlayerListInvoker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Owns the scheduled player saves and counters for one Minecraft server.
 */
public final class PlayerAutosaves {

    private final Set<ServerPlayer> savedPlayers = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean periodicSavePending;
    private long cycles;
    private long earlyAttempts;
    private long deadlineAttempts;

    public void beforeDeadline(PlayerList players, int ticksRemaining) {
        // The deadline tick also handles the world save and any players missed by this window.
        if (ticksRemaining > 1 && ticksRemaining - 1 <= players.getPlayerCount()) {
            earlyAttempts += saveRemainingPlayers(players, 1);
        }
    }

    public boolean periodicSave(BooleanSupplier saveEverything) {
        cycles++;
        periodicSavePending = true;
        try {
            return saveEverything.getAsBoolean();
        } finally {
            periodicSavePending = false;
            savedPlayers.clear();
        }
    }

    public void savePlayers(PlayerList players) {
        if (periodicSavePending) {
            periodicSavePending = false;
            deadlineAttempts += saveRemainingPlayers(players, players.getPlayerCount());
        } else {
            players.saveAll();
        }
    }

    public AutosaveStats stats() {
        return new AutosaveStats(cycles, earlyAttempts, deadlineAttempts);
    }

    private int saveRemainingPlayers(PlayerList players, int limit) {
        var invoker = (PlayerListInvoker) players;
        int attempts = 0;
        for (var player : players.getPlayers()) {
            if (savedPlayers.contains(player)) {
                continue;
            }
            invoker.takt$savePlayer(player);
            savedPlayers.add(player);
            if (++attempts == limit) {
                break;
            }
        }
        return attempts;
    }
}
