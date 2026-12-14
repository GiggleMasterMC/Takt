package io.github.smolblackhole.takt.diagnostics;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TaktStatusCommand {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaktStatusCommand.class);

    private TaktStatusCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create(
            List<Function<MinecraftServer, Component>> status) {
        return Commands.literal("status")
                .executes(context -> showStatus(context.getSource(), status));
    }

    static int showStatus(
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
