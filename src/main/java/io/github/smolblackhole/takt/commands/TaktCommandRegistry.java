package io.github.smolblackhole.takt.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Registers one permission-checked command tree with a namespace for add-ons */
public final class TaktCommandRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger(TaktCommandRegistry.class);

    private final List<Command> entries = new ArrayList<>();

    public void add(
            String modId,
            Function<CommandBuildContext, LiteralArgumentBuilder<CommandSourceStack>> command) {
        entries.add(new Command(modId, command));
    }

    public void install() {
        CommandRegistrationCallback.EVENT.register(
                (dispatcher, context, environment) -> register(dispatcher, context));
    }

    public void register(
            CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context) {
        if (dispatcher.getRoot().getChild("takt") != null) {
            LOGGER.warn("Could not register Takt commands because /takt is already in use");
            return;
        }
        var root =
                Commands.literal("takt")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .build();
        var extensions = Commands.literal("extensions").build();
        for (var entry : entries) {
            try {
                var command = entry.factory.apply(context).build();
                registerCommand(root, extensions, entry.modId, command);
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn(
                        "Could not register a Takt command contributed by {}",
                        entry.modId,
                        failure);
            }
        }
        if (!extensions.getChildren().isEmpty()) {
            root.addChild(extensions);
        }
        dispatcher.getRoot().addChild(root);
    }

    private static void registerCommand(
            LiteralCommandNode<CommandSourceStack> root,
            LiteralCommandNode<CommandSourceStack> extensions,
            String modId,
            LiteralCommandNode<CommandSourceStack> command) {
        if (modId.equals("takt")) {
            if (command.getName().equals(extensions.getName())) {
                LOGGER.warn("Ignoring the reserved Takt extensions command");
                return;
            }
            addChild(root, command, modId);
            return;
        }

        var namespace = extensions.getChild(modId);
        if (namespace == null) {
            namespace = Commands.literal(modId).build();
            extensions.addChild(namespace);
        }
        addChild(namespace, command, modId);
    }

    private static void addChild(
            CommandNode<CommandSourceStack> parent,
            LiteralCommandNode<CommandSourceStack> command,
            String modId) {
        // Brigadier merges same-named children, which would let a second contributor replace code
        if (parent.getChild(command.getName()) != null) {
            LOGGER.warn(
                    "Ignoring duplicate Takt command {} contributed by {}",
                    command.getName(),
                    modId);
            return;
        }
        parent.addChild(command);
    }

    private record Command(
            String modId,
            Function<CommandBuildContext, LiteralArgumentBuilder<CommandSourceStack>> factory) {}
}
