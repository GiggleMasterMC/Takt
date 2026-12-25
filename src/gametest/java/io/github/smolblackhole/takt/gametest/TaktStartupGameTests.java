package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.features.autosave.AutosaveStatus;
import io.github.smolblackhole.takt.features.autosave.PlayerAutosaves;
import io.github.smolblackhole.takt.integrations.carpet.CarpetPacketContext;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.fabricmc.fabric.impl.networking.context.PacketContextImpl;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;

public final class TaktStartupGameTests {

    @GameTest
    public void carpetFillsOnlyMissingPacketContextKeys(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var context = ((PacketContextProvider) connection).getPacketContext();
        CarpetPacketContext.initialize(context, server);
        helper.assertTrue(context.get(PacketContextImpl.SERVER_INSTANCE) == server, "Server set");
        helper.assertTrue(
                context.get(PacketContextImpl.REGISTRY_ACCESS) == server.registryAccess(),
                "Registry access set");

        var partial =
                ((PacketContextProvider) new Connection(PacketFlow.SERVERBOUND)).getPacketContext();
        partial.set(PacketContextImpl.REGISTRY_ACCESS, RegistryAccess.EMPTY);
        CarpetPacketContext.initialize(partial, server);
        helper.assertTrue(
                partial.get(PacketContextImpl.SERVER_INSTANCE) == server, "Missing server set");
        helper.assertTrue(
                partial.get(PacketContextImpl.REGISTRY_ACCESS) == RegistryAccess.EMPTY,
                "Existing registry access preserved");
        helper.succeed();
    }

    @GameTest
    public void switchesAutosaveMixinsAndDiagnosticsTogether(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        boolean hasAutosaveMixins = server instanceof PlayerAutosaves.Source;
        // The status provider casts the server to Source, so both sides need the same switch
        boolean hasAutosaveStatus = TaktConfig.get().hasExtension(AutosaveStatus.class.getName());

        helper.assertTrue(
                hasAutosaveMixins == hasAutosaveStatus, "Autosave status and mixins must agree");
        helper.succeed();
    }
}
