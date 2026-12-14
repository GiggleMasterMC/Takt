package io.github.smolblackhole.takt.diagnostics;

import java.util.List;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

public final class TaktStatusCommand {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaktStatusCommand.class);

    private TaktStatusCommand() {
    }

    public static void register(List<Function<MinecraftServer, Component>> status) {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment)
                -> dispatcher.register(Commands.literal("takt")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("status")
                                .executes(context -> showStatus(context.getSource(), status)))));
    }

    private static int showStatus(CommandSourceStack source, List<Function<MinecraftServer, Component>> status) {
        for (var line : status) {
            try {
                var message = line.apply(source.getServer());
                source.sendSuccess(() -> message, false);
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("Could not read a Takt status contribution", failure);
                source.sendFailure(Component.literal("A Takt status contribution is unavailable"));
            }
        }
        return 1;
    }
}
