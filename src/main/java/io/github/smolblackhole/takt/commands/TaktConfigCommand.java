package io.github.smolblackhole.takt.commands;

import static io.github.smolblackhole.takt.commands.CommandOutput.send;
import static io.github.smolblackhole.takt.commands.CommandOutput.stateColor;
import static io.github.smolblackhole.takt.commands.CommandOutput.stateLabel;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.config.TaktConfig.Feature;
import java.io.IOException;
import java.util.ArrayList;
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
        var changes = new ArrayList<Component>();
        // Both lists follow the same immutable feature index
        int index = 0;
        for (var group : FeatureGroup.from(preview)) {
            var current = running.get(index++);
            int start = changes.size();
            if (changed(current, group.root())) {
                changes.add(transition(group.label(), current, group.root()));
            }
            for (var child : group.children()) {
                var previous = running.get(index++);
                if (!changed(previous, child)) {
                    continue;
                }
                if (changes.size() == start) {
                    changes.add(Component.literal(group.label()).withStyle(ChatFormatting.AQUA));
                }
                changes.add(transition("  " + child.id(), previous, child));
            }
        }
        if (changes.isEmpty()) {
            send(source, Component.literal("No pending changes"));
            return 1;
        }
        send(source, Component.literal("Takt next restart").withStyle(ChatFormatting.AQUA));
        changes.forEach(line -> send(source, line));
        return 1;
    }

    private static boolean changed(Feature current, Feature next) {
        return current.enabled() != next.enabled()
                || next.invalidValue() != null
                || !current.reason().equals(next.reason())
                || current.settingsChanged(next);
    }

    private static Component transition(String label, Feature current, Feature next) {
        var change = label + " " + stateLabel(current) + " -> " + stateLabel(next);
        var reason = next.reason();
        if (next.invalidValue() != null) {
            reason = "Invalid value \"" + next.invalidValue() + "\"";
        } else if (current.enabled() && next.enabled() && current.settingsChanged(next)) {
            reason = "settings changed";
        }
        return Component.literal(change).withStyle(stateColor(next)).append(" (" + reason + ")");
    }
}
