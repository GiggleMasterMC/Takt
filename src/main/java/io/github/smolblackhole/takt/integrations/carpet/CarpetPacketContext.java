package io.github.smolblackhole.takt.integrations.carpet;

import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.impl.networking.context.PacketContextImpl;
import net.minecraft.server.MinecraftServer;

public final class CarpetPacketContext {
    private CarpetPacketContext() {}

    public static void initialize(PacketContext context, MinecraftServer server) {
        // Fabric 6.4 can initialize the public aliases to null when a Connection loads first
        if (context.get(PacketContextImpl.SERVER_INSTANCE) == null) {
            context.set(PacketContextImpl.SERVER_INSTANCE, server);
        }
        if (context.get(PacketContextImpl.REGISTRY_ACCESS) == null) {
            context.set(PacketContextImpl.REGISTRY_ACCESS, server.registryAccess());
        }
    }
}
