package io.github.smolblackhole.takt.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.smolblackhole.takt.features.autosave.PlayerAutosaves;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.players.PlayerList;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.storage.LevelResource;

public final class AutosaveGameTests {

    @GameTest
    public void claimsOnlyOnePeriodicPass(GameTestHelper test) throws IOException {
        var server = test.getLevel().getServer();
        var players = server.getPlayerList();
        var saves = PlayerAutosaves.forServer(server);
        try (var roster = new TestRoster(test)) {
            var first = roster.connect(10);
            saves.beforeDeadline(players, 2);
            first.experienceLevel = 11;
            var late = roster.connect(20);
            long attempts = saves.stats().deadlineAttempts();
            saves.periodicSave(
                    () -> {
                        saves.savePlayers(players);
                        test.assertTrue(roster.hasSave(late), "Save a last-tick arrival");
                        test.assertValueEqual(
                                saves.stats().deadlineAttempts() - attempts,
                                1L,
                                "Skip the early save");
                        late.experienceLevel = 21;
                        saves.savePlayers(players);
                        return true;
                    });
            test.assertValueEqual(
                    roster.savedLevel(first), 11, "Manual pass saves the early player");
            test.assertValueEqual(roster.savedLevel(late), 21, "Manual pass saves the late player");
            test.assertFalse(saves.isAtDeadline(), "Release the periodic pass");
        }
        test.succeed();
    }

    @GameTest
    public void retriesFailedStatsAtDeadline(GameTestHelper helper) throws IOException {
        checkJsonRetry(helper, LevelResource.PLAYER_STATS_DIR);
    }

    @GameTest
    public void retriesFailedAdvancementsAtDeadline(GameTestHelper helper) throws IOException {
        checkJsonRetry(helper, LevelResource.PLAYER_ADVANCEMENTS_DIR);
    }

    private static void checkJsonRetry(GameTestHelper helper, LevelResource blockedDirectory)
            throws IOException {
        var server = helper.getLevel().getServer();
        var players = server.getPlayerList();
        var autosaves = PlayerAutosaves.forServer(server);
        try (var roster = new TestRoster(helper)) {
            var player = roster.connect(10);
            var otherPlayer = roster.connect(20);
            player.awardStat(Stats.JUMP, 7);
            var advancement =
                    server.getAdvancements()
                            .get(Identifier.withDefaultNamespace("story/mine_stone"));
            helper.assertTrue(
                    player.getAdvancements().award(advancement, "get_stone"),
                    "Awarded the criterion");

            var name = player.getUUID() + ".json";
            var stats = server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(name);
            var advancements =
                    server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(name);
            var blocked = server.getWorldPath(blockedDirectory).resolve(name);
            var other = blocked.equals(stats) ? advancements : stats;
            var before = autosaves.stats();
            Files.createDirectories(blocked.getParent());
            Files.createDirectory(blocked);
            try {
                autosaves.beforeDeadline(players, 3);
                helper.assertValueEqual(
                        roster.savedLevel(player), 10, "NBT succeeded before the JSON failure");
                helper.assertTrue(Files.isRegularFile(other), "The other JSON file was written");
                helper.assertTrue(Files.isDirectory(blocked), "The failed path is still blocked");
            } finally {
                Files.delete(blocked);
            }

            player.experienceLevel = 11;
            player.awardStat(Stats.JUMP, 2);
            autosaves.beforeDeadline(players, 2);
            helper.assertValueEqual(
                    roster.savedLevel(otherPlayer), 20, "The next player still gets an early save");
            otherPlayer.experienceLevel = 21;
            helper.assertFalse(Files.exists(blocked), "No retry on the next early tick");
            autosaves.periodicSave(() -> server.saveEverything(true, false, false));
            helper.assertValueEqual(
                    autosaves.stats().earlyAttempts() - before.earlyAttempts(),
                    2L,
                    "One early attempt per player");
            helper.assertValueEqual(
                    roster.savedLevel(otherPlayer),
                    20,
                    "The successful player was not saved twice");
            helper.assertValueEqual(
                    autosaves.stats().deadlineAttempts() - before.deadlineAttempts(),
                    1L,
                    "One deadline retry");
            helper.assertValueEqual(
                    roster.savedLevel(player), 11, "The retry saved the current NBT");
            helper.assertValueEqual(
                    readJson(stats)
                            .getAsJsonObject("stats")
                            .getAsJsonObject("minecraft:custom")
                            .get("minecraft:jump")
                            .getAsInt(),
                    9,
                    "The retry saved the current jump count");
            helper.assertTrue(
                    readJson(advancements)
                            .getAsJsonObject("minecraft:story/mine_stone")
                            .getAsJsonObject("criteria")
                            .has("get_stone"),
                    "The retry saved the criterion");
        }
        helper.succeed();
    }

    private static JsonObject readJson(Path path) throws IOException {
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }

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
