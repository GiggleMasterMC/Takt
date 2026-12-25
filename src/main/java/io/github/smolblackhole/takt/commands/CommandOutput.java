package io.github.smolblackhole.takt.commands;

import io.github.smolblackhole.takt.config.TaktConfig.Feature;
import java.util.List;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CommandOutput {
    private static final Logger LOGGER = LoggerFactory.getLogger(CommandOutput.class);

    private CommandOutput() {}

    static String stateLabel(Feature feature) {
        return feature.enabled() ? "on" : "off";
    }

    static ChatFormatting stateColor(Feature feature) {
        if (feature.enabled()) {
            return ChatFormatting.GREEN;
        }
        return feature.blocked() ? ChatFormatting.RED : ChatFormatting.GRAY;
    }

    static void send(CommandSourceStack source, Component message) {
        source.sendSuccess(() -> message, false);
    }

    public static int showContributions(
            CommandSourceStack source, List<Function<MinecraftServer, Component>> providers) {
        for (var provider : providers) {
            try {
                var message = provider.apply(source.getServer());
                send(source, message);
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("Could not read a Takt status contribution", failure);
                source.sendFailure(Component.literal("A Takt status contribution is unavailable"));
            }
        }
        return 1;
    }
}
