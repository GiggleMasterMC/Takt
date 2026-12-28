package io.github.smolblackhole.takt.commands;

import static io.github.smolblackhole.takt.commands.CommandOutput.send;
import static io.github.smolblackhole.takt.commands.CommandOutput.stateColor;
import static io.github.smolblackhole.takt.commands.CommandOutput.stateLabel;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.config.TaktConfig.Feature;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

public final class TaktStatusCommand {

    private TaktStatusCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create(
            TaktConfig config, List<Function<MinecraftServer, Component>> status) {
        var groups = FeatureGroup.from(config.features());
        long active = config.features().stream().filter(Feature::enabled).count();
        long inactive = config.features().size() - active;
        var command = Commands.literal("status");
        command.executes(
                ctx -> {
                    showList(
                            ctx.getSource(), "features", groups, active, inactive, feature -> true);
                    return CommandOutput.showContributions(ctx.getSource(), status);
                });
        var enabled = Commands.literal("active");
        enabled.executes(
                ctx -> showList(ctx.getSource(), "active", groups, active, 0, Feature::enabled));
        var disabled = Commands.literal("inactive");
        disabled.executes(
                ctx ->
                        showList(
                                ctx.getSource(),
                                "inactive",
                                groups,
                                0,
                                inactive,
                                feature -> !feature.enabled()));
        command.then(enabled).then(disabled);
        for (var group : groups) {
            command.then(createDetail(group));
            for (var child : group.children()) {
                command.then(createDetail(new FeatureGroup(child, List.of())));
            }
        }
        return command;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> createDetail(FeatureGroup group) {
        var detail = Commands.literal(group.root().id());
        return detail.executes(ctx -> showDetails(ctx.getSource(), group));
    }

    private static int showList(
            CommandSourceStack source,
            String title,
            List<FeatureGroup> groups,
            long active,
            long inactive,
            Predicate<Feature> include) {
        var counts = active + " active, " + inactive + " inactive";
        send(
                source,
                Component.literal("Takt " + title + " | " + counts).withStyle(ChatFormatting.AQUA));
        for (var group : groups) {
            boolean showRoot = include.test(group.root());
            if (showRoot) {
                showFeatureState(source, group.label(), group.root());
            }
            for (var child : group.children()) {
                if (include.test(child)) {
                    showFeatureState(source, showRoot ? "  " + child.id() : child.id(), child);
                }
            }
        }
        return 1;
    }

    private static int showDetails(CommandSourceStack source, FeatureGroup group) {
        showFeatureState(source, group.label(), group.root());
        send(source, Component.literal(group.root().description()));
        for (var child : group.children()) {
            showFeatureState(source, "  " + child.id(), child);
        }
        return 1;
    }

    private static void showFeatureState(CommandSourceStack source, String label, Feature feature) {
        var line = Component.literal(label + "=");
        line.append(Component.literal(stateLabel(feature)).withStyle(stateColor(feature)));
        line.append(
                Component.literal(" (" + feature.reason() + ")").withStyle(ChatFormatting.GRAY));
        send(source, line);
    }
}
