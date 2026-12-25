package io.github.smolblackhole.takt.extensions;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.smolblackhole.takt.api.TaktExtension;
import io.github.smolblackhole.takt.commands.TaktCommandRegistry;
import io.github.smolblackhole.takt.config.TaktConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ExtensionRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExtensionRegistry.class);

    private final List<Function<MinecraftServer, Component>> status;
    private final List<Function<MinecraftServer, Component>> sampleContext;
    private final List<Command> commands;

    private ExtensionRegistry(List<Contributions> accepted) {
        status = accepted.stream().flatMap(entry -> entry.status.stream()).toList();
        sampleContext = accepted.stream().flatMap(entry -> entry.sampleContext.stream()).toList();
        commands = accepted.stream().flatMap(entry -> entry.commands.stream()).toList();
    }

    public static ExtensionRegistry load(TaktConfig config) {
        var accepted = new ArrayList<Contributions>();
        var entries =
                FabricLoader.getInstance()
                        .getEntrypointContainers(TaktExtension.ENTRYPOINT, TaktExtension.class);
        for (var entry : entries) {
            var modId = entry.getProvider().getMetadata().getId();
            if (modId.equals("takt") && !config.hasExtension(entry.getDefinition())) {
                continue;
            }
            try {
                var staged = new Contributions(modId);
                entry.getEntrypoint().register(staged);
                accepted.add(staged);
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("Could not register Takt extension {}", entry.getDefinition(), failure);
            }
        }
        return new ExtensionRegistry(accepted);
    }

    public List<Function<MinecraftServer, Component>> status() {
        return status;
    }

    public void registerCommands(TaktCommandRegistry registry) {
        for (var command : commands) {
            registry.add(
                    command.modId(), context -> command.factory().create(context, sampleContext));
        }
    }

    private record Command(String modId, CommandFactory factory) {}

    public interface BuiltinRegistration extends TaktExtension.Registration {
        void commandWithContext(CommandFactory factory);
    }

    @FunctionalInterface
    public interface CommandFactory {
        LiteralArgumentBuilder<CommandSourceStack> create(
                CommandBuildContext context,
                List<Function<MinecraftServer, Component>> sampleContext);
    }

    private static final class Contributions implements BuiltinRegistration {
        private final String modId;
        private final List<Function<MinecraftServer, Component>> status = new ArrayList<>();
        private final List<Function<MinecraftServer, Component>> sampleContext = new ArrayList<>();
        private final List<Command> commands = new ArrayList<>();

        private Contributions(String modId) {
            this.modId = modId;
        }

        @Override
        public void status(Function<MinecraftServer, Component> provider) {
            status.add(Objects.requireNonNull(provider, "status"));
        }

        @Override
        public void sampleContext(Function<MinecraftServer, Component> provider) {
            sampleContext.add(Objects.requireNonNull(provider, "sample context"));
        }

        @Override
        public void command(
                Function<CommandBuildContext, LiteralArgumentBuilder<CommandSourceStack>> factory) {
            Objects.requireNonNull(factory, "command");
            commandWithContext((context, samples) -> factory.apply(context));
        }

        @Override
        public void commandWithContext(CommandFactory factory) {
            commands.add(new Command(modId, Objects.requireNonNull(factory, "command")));
        }
    }
}
