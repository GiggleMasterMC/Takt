package io.github.smolblackhole.takt;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.smolblackhole.takt.api.TaktExtension;
import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.diagnostics.TaktCommandRegistry;
import io.github.smolblackhole.takt.diagnostics.TaktSampleCommand;
import io.github.smolblackhole.takt.diagnostics.TaktStatusCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class Takt implements DedicatedServerModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger(Takt.class);

    @Override
    public void onInitializeServer() {
        var config = TaktConfig.get();
        var status = new ArrayList<Function<MinecraftServer, Component>>();
        var sampleContext = new ArrayList<Function<MinecraftServer, Component>>();
        var commands = new TaktCommandRegistry();
        status.add(server -> Component.literal(config.status()));
        commands.add("takt", context -> TaktStatusCommand.create(List.copyOf(status)));
        commands.add("takt", context -> TaktSampleCommand.create(List.copyOf(sampleContext)));
        for (var entry :
                FabricLoader.getInstance()
                        .getEntrypointContainers(TaktExtension.ENTRYPOINT, TaktExtension.class)) {
            var modId = entry.getProvider().getMetadata().getId();
            if (modId.equals("takt") && !config.hasExtension(entry.getDefinition())) {
                continue;
            }
            try {
                var contributed = new Contributions();
                entry.getEntrypoint().register(contributed);
                status.addAll(List.copyOf(contributed.status));
                sampleContext.addAll(List.copyOf(contributed.sampleContext));
                for (var command : contributed.commands) {
                    commands.add(modId, command);
                }
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("Could not register Takt extension {}", entry.getDefinition(), failure);
            }
        }
        commands.install();
    }

    private static final class Contributions implements TaktExtension.Registration {
        private final List<Function<MinecraftServer, Component>> status = new ArrayList<>();
        private final List<Function<MinecraftServer, Component>> sampleContext = new ArrayList<>();
        private final List<
                        Function<CommandBuildContext, LiteralArgumentBuilder<CommandSourceStack>>>
                commands = new ArrayList<>();

        @Override
        public void status(Function<MinecraftServer, Component> status) {
            this.status.add(Objects.requireNonNull(status, "status"));
        }

        @Override
        public void command(
                Function<CommandBuildContext, LiteralArgumentBuilder<CommandSourceStack>> command) {
            commands.add(Objects.requireNonNull(command, "command"));
        }

        @Override
        public void sampleContext(Function<MinecraftServer, Component> status) {
            sampleContext.add(Objects.requireNonNull(status, "sample context"));
        }
    }
}
