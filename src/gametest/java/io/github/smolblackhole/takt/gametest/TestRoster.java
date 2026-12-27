package io.github.smolblackhole.takt.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.storage.LevelResource;

public final class TestRoster implements AutoCloseable {
    private final ServerLevel level;
    private final PlayerList players;
    private final ArrayList<ServerPlayer> owned = new ArrayList<>();

    public TestRoster(GameTestHelper test) {
        level = test.getLevel();
        players = level.getServer().getPlayerList();
        test.assertValueEqual(players.getPlayerCount(), 0, "Start with an empty roster");
    }

    public ServerPlayer connect(int xp) {
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "Save" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player =
                new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        owned.add(player);
        players.placeNewPlayer(connection, player, cookie);
        player.experienceLevel = xp;
        return player;
    }

    void disconnect(ServerPlayer player) {
        players.remove(player);
    }

    void moveToFront(ServerPlayer first) {
        players.getPlayers().sort(Comparator.comparingInt(player -> player == first ? 0 : 1));
    }

    boolean hasSave(ServerPlayer player) {
        return Files.exists(saveFile(player));
    }

    int savedLevel(ServerPlayer player) throws IOException {
        return NbtIo.readCompressed(saveFile(player), NbtAccounter.unlimitedHeap())
                .getIntOr("XpLevel", -1);
    }

    private Path saveFile(ServerPlayer player) {
        return level.getServer()
                .getWorldPath(LevelResource.PLAYER_DATA_DIR)
                .resolve(player.getUUID() + ".dat");
    }

    @Override
    public void close() throws IOException {
        for (var player : owned) {
            if (players.getPlayer(player.getUUID()) == player) {
                disconnect(player);
            }
            var file = saveFile(player);
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + "_old"));
            var server = level.getServer();
            String json = player.getUUID() + ".json";
            Files.deleteIfExists(server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(json));
            Files.deleteIfExists(
                    server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(json));
        }
    }
}
