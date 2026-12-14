package io.github.smolblackhole.takt.diagnostics;

import java.util.List;
import java.util.function.Function;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TaktStatusCommand {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaktStatusCommand.class);

    private TaktStatusCommand() {}

    public static void register(List<Function<MinecraftServer, Component>> status) {
        CommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess, environment) -> {
                    var rootCommand = Commands.literal("takt");
                    rootCommand.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));

                    var statusCommand = Commands.literal("status");
                    statusCommand.executes(context -> showStatus(context.getSource(), status));
                    dispatcher.register(rootCommand.then(statusCommand));
                });
    }

    private static int showStatus(
            CommandSourceStack source, List<Function<MinecraftServer, Component>> status) {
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
