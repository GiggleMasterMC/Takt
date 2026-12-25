package io.github.smolblackhole.takt.commands;

import static io.github.smolblackhole.takt.commands.CommandOutput.send;
import static io.github.smolblackhole.takt.commands.CommandOutput.stateColor;
import static io.github.smolblackhole.takt.commands.CommandOutput.stateLabel;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.config.TaktConfig.Feature;
import java.io.IOException;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TaktConfigCommand {
    private static final Logger LOGGER = LoggerFactory.getLogger(TaktConfigCommand.class);

    private TaktConfigCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create(TaktConfig config) {
        var check = Commands.literal("check");
        check.executes(ctx -> previewRestart(ctx.getSource(), config));
        return Commands.literal("config").then(check);
    }

    private static int previewRestart(CommandSourceStack source, TaktConfig config) {
        try {
            var preview = config.preview();
            return showChanges(source, config.features(), preview);
        } catch (IOException | IllegalArgumentException failure) {
            LOGGER.warn("Could not read takt.properties", failure);
            source.sendFailure(
                    Component.literal("Cannot read takt.properties. See the server log"));
            return 0;
        }
    }

    private static int showChanges(
            CommandSourceStack source, List<Feature> running, List<Feature> preview) {
        // Both lists follow the same immutable feature index
        boolean changed = false;
        for (int i = 0; i < preview.size(); i++) {
            var current = running.get(i);
            var next = preview.get(i);
            boolean settingsChanged = current.settingsChanged(next);
            if (current.enabled() == next.enabled()
                    && next.invalidValue() == null
                    && current.reason().equals(next.reason())
                    && !settingsChanged) {
                continue;
            }
            if (!changed) {
                send(source, Component.literal("Takt next restart").withStyle(ChatFormatting.AQUA));
                changed = true;
            }
            var change = stateLabel(current) + " -> " + stateLabel(next);
            var transition = next.id() + " " + change;
            var reason = next.reason();
            if (current.enabled() && next.enabled() && settingsChanged) {
                reason = "settings changed";
            }
            if (next.invalidValue() != null) {
                reason = "Invalid value \"" + next.invalidValue() + "\"";
            }
            var line = Component.literal(transition).withStyle(stateColor(next));
            send(source, line.append(" (" + reason + ")"));
        }
        if (!changed) {
            send(source, Component.literal("No pending changes"));
        }
        return 1;
    }
}
