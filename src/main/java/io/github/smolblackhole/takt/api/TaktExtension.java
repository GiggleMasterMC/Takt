package io.github.smolblackhole.takt.api;

import java.util.function.Function;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/** Registers contributions during dedicated server initialization. */
public interface TaktExtension {

    String ENTRYPOINT = "takt:extension";

    void register(Registration registration);

    interface Registration {

        /** Adds a status line read on the server thread when an operator requests it. */
        void status(Function<MinecraftServer, Component> status);
    }
}
