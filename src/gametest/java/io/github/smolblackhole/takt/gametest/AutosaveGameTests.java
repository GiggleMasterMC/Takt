package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.autosave.PlayerAutosaves;
import java.io.IOException;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.players.PlayerList;

public final class AutosaveGameTests {

    @GameTest
    public void savesAcrossRosterChanges(GameTestHelper helper) throws IOException {
        var server = helper.getLevel().getServer();
        var players = server.getPlayerList();
        var autosaves = PlayerAutosaves.forServer(server);
        try (var roster = new TestRoster(helper)) {
            // Give each player a different saved value so the test can identify each write
            int firstXp = 10;
            int secondXp = 20;
            int lastXp = 30;
            int newcomerXp = 40;
            var first = roster.connect(firstXp);
            var second = roster.connect(secondXp);
            var last = roster.connect(lastXp);
            var before = autosaves.stats();
            int ticksRemaining = players.getPlayerCount() + 1;

            autosaves.beforeDeadline(players, ticksRemaining--);
            helper.assertValueEqual(
                    roster.savedLevel(first), firstXp, "First player was saved early");
            // Replace the first player without changing the count between early ticks
            roster.disconnect(first);
            var newcomer = roster.connect(newcomerXp);

            autosaves.beforeDeadline(players, ticksRemaining--);
            helper.assertValueEqual(
                    roster.savedLevel(second),
                    secondXp,
                    "Logout did not shift the cursor past the next player");

            // Move the unsaved newcomer ahead of the old cursor
            roster.moveToFront(newcomer);
            autosaves.beforeDeadline(players, ticksRemaining);
            helper.assertValueEqual(
                    roster.savedLevel(newcomer),
                    newcomerXp,
                    "Early saves follow the reordered roster");
            helper.assertFalse(roster.hasSave(last), "One player was saved on each early tick");

            // A second write during the same cycle would overwrite these snapshots
            second.experienceLevel++;
            int newcomerNextXp = newcomerXp + 1;
            newcomer.experienceLevel = newcomerNextXp;
            saveAtDeadline(autosaves, players);
            helper.assertValueEqual(
                    roster.savedLevel(last), lastXp, "Deadline saves the remaining player");
            helper.assertValueEqual(
                    roster.savedLevel(second), secondXp, "Deadline skips a successful early save");
            helper.assertValueEqual(
                    roster.savedLevel(newcomer),
                    newcomerXp,
                    "Deadline skips the newcomer already saved");
            helper.assertValueEqual(
                    autosaves.stats().earlyAttempts() - before.earlyAttempts(),
                    3L,
                    "Three early attempts");
            helper.assertValueEqual(
                    autosaves.stats().deadlineAttempts() - before.deadlineAttempts(),
                    1L,
                    "One deadline attempt");

            autosaves.beforeDeadline(players, players.getPlayerCount() + 1);
            helper.assertValueEqual(
                    roster.savedLevel(newcomer),
                    newcomerNextXp,
                    "The next cycle starts at the front again");
            saveAtDeadline(autosaves, players);
        }
        helper.succeed();
    }

    private static void saveAtDeadline(PlayerAutosaves autosaves, PlayerList players) {
        autosaves.periodicSave(
                () -> {
                    autosaves.savePlayers(players);
                    return true;
                });
    }
}
