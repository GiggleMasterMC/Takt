package io.github.smolblackhole.takt.gametest;

import com.mojang.authlib.GameProfile;
import io.github.smolblackhole.takt.autosave.PlayerAutosaves;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.storage.LevelResource;

public final class AutosaveGameTests {

    @GameTest
    public void savesAcrossRosterChanges(GameTestHelper helper) throws IOException {
        var server = helper.getLevel().getServer();
        var players = server.getPlayerList();
        var autosaves = PlayerAutosaves.forServer(server);
        var connected = new ArrayList<ServerPlayer>();
        try {
            // Give each player a different saved value so the test can identify each write
            int firstXp = 10;
            int secondXp = 20;
            int lastXp = 30;
            int newcomerXp = 40;
            var first = connect(helper, connected, firstXp);
            var second = connect(helper, connected, secondXp);
            var last = connect(helper, connected, lastXp);
            var before = autosaves.stats();
            int ticksRemaining = players.getPlayerCount() + 1;

            autosaves.beforeDeadline(players, ticksRemaining--);
            helper.assertValueEqual(savedLevel(first), firstXp, "First player was saved early");
            // Replace the first player without changing the count between early ticks
            players.remove(first);
            connected.remove(first);
            var newcomer = connect(helper, connected, newcomerXp);

            autosaves.beforeDeadline(players, ticksRemaining--);
            helper.assertValueEqual(
                    savedLevel(second),
                    secondXp,
                    "Logout did not shift the cursor past the next player");

            // Move the unsaved newcomer ahead of the old cursor
            players.getPlayers()
                    .sort(Comparator.comparingInt(player -> player == newcomer ? 0 : 1));
            autosaves.beforeDeadline(players, ticksRemaining);
            helper.assertValueEqual(
                    savedLevel(newcomer), newcomerXp, "Early saves follow the reordered roster");
            helper.assertFalse(
                    Files.exists(saveFile(last)), "One player was saved on each early tick");

            // A second write during the same cycle would overwrite these snapshots
            second.experienceLevel++;
            int newcomerNextXp = newcomerXp + 1;
            newcomer.experienceLevel = newcomerNextXp;
            saveAtDeadline(autosaves, players);
            helper.assertValueEqual(
                    savedLevel(last), lastXp, "Deadline saves the remaining player");
            helper.assertValueEqual(
                    savedLevel(second), secondXp, "Deadline skips a successful early save");
            helper.assertValueEqual(
                    savedLevel(newcomer), newcomerXp, "Deadline skips the newcomer already saved");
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
                    savedLevel(newcomer),
                    newcomerNextXp,
                    "The next cycle starts at the front again");
            saveAtDeadline(autosaves, players);
        } finally {
            connected.forEach(players::remove);
        }
        helper.succeed();
    }

    private static ServerPlayer connect(
            GameTestHelper helper, List<ServerPlayer> connected, int xp) {
        var level = helper.getLevel();
        var server = level.getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "Save" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        connected.add(player);
        player.experienceLevel = xp;
        return player;
    }

    private static void saveAtDeadline(PlayerAutosaves autosaves, PlayerList players) {
        autosaves.periodicSave(
                () -> {
                    autosaves.savePlayers(players);
                    return true;
                });
    }

    private static Path saveFile(ServerPlayer player) {
        return player.level()
                .getServer()
                .getWorldPath(LevelResource.PLAYER_DATA_DIR)
                .resolve(player.getUUID() + ".dat");
    }

    private static int savedLevel(ServerPlayer player) throws IOException {
        return NbtIo.readCompressed(saveFile(player), NbtAccounter.unlimitedHeap())
                .getIntOr("XpLevel", -1);
    }
}
