package io.github.smolblackhole.takt.commands;

import static io.github.smolblackhole.takt.commands.CommandOutput.send;
import static io.github.smolblackhole.takt.commands.CommandOutput.stateColor;
import static io.github.smolblackhole.takt.commands.CommandOutput.stateLabel;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.config.TaktConfig.Feature;
import java.util.List;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

public final class TaktStatusCommand {

    private TaktStatusCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create(
            TaktConfig config, List<Function<MinecraftServer, Component>> status) {
        var features = config.features();
        long active = features.stream().filter(Feature::enabled).count();
        var command = Commands.literal("status");
        command.executes(ctx -> showOverview(ctx.getSource(), features, active, status));
        command.then(createFilter("active", features, true));
        command.then(createFilter("inactive", features, false));
        for (var feature : features) {
            var detail = Commands.literal(feature.id());
            detail.executes(ctx -> showFeatureDetails(ctx.getSource(), feature));
            command.then(detail);
        }
        return command;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> createFilter(
            String name, List<Feature> features, boolean active) {
        var selected = features.stream().filter(feature -> feature.enabled() == active).toList();
        var title = "Takt " + name;
        var filter = Commands.literal(name);
        int activeCount = active ? selected.size() : 0;
        filter.executes(ctx -> showFeatureList(ctx.getSource(), title, selected, activeCount));
        return filter;
    }

    private static int showOverview(
            CommandSourceStack source,
            List<Feature> features,
            long active,
            List<Function<MinecraftServer, Component>> status) {
        showFeatureList(source, "Takt features", features, active);
        return CommandOutput.showContributions(source, status);
    }

    private static int showFeatureList(
            CommandSourceStack source, String title, List<Feature> features, long active) {
        var counts = active + " active, " + (features.size() - active) + " inactive";
        send(source, Component.literal(title + " | " + counts).withStyle(ChatFormatting.AQUA));
        for (var feature : features) {
            showFeatureState(source, feature);
        }
        return 1;
    }

    private static int showFeatureDetails(CommandSourceStack source, Feature feature) {
        showFeatureState(source, feature);
        send(source, Component.literal(feature.description()));
        return 1;
    }

    private static void showFeatureState(CommandSourceStack source, Feature feature) {
        var line = Component.literal(feature.id() + "=");
        line.append(Component.literal(stateLabel(feature)).withStyle(stateColor(feature)));
        line.append(
                Component.literal(" (" + feature.reason() + ")").withStyle(ChatFormatting.GRAY));
        send(source, line);
    }
}
