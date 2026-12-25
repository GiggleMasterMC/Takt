package io.github.smolblackhole.takt.api;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.function.Function;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/** Registers contributions during dedicated server initialization */
public interface TaktExtension {

    String ENTRYPOINT = "takt:extension";

    void register(Registration registration);

    interface Registration {

        /** Adds a status line read on the server thread when an operator requests it */
        void status(Function<MinecraftServer, Component> status);

        /** Adds an operator command under the provider's mod ID in {@code /takt extensions} */
        void command(
                Function<CommandBuildContext, LiteralArgumentBuilder<CommandSourceStack>> command);

        /** Adds current context to a sample report without including it in the measured window */
        void sampleContext(Function<MinecraftServer, Component> status);
    }
}
