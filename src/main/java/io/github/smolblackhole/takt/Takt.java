package io.github.smolblackhole.takt;

import io.github.smolblackhole.takt.api.TaktExtension;
import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.diagnostics.TaktStatusCommand;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.loader.api.FabricLoader;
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
        status.add(server -> Component.literal(config.status()));
        for (var entry :
                FabricLoader.getInstance()
                        .getEntrypointContainers(TaktExtension.ENTRYPOINT, TaktExtension.class)) {
            if (entry.getProvider().getMetadata().getId().equals("takt")
                    && !config.hasExtension(entry.getDefinition())) {
                continue;
            }
            try {
                var contributed = new ArrayList<Function<MinecraftServer, Component>>();
                entry.getEntrypoint().register(contributed::add);
                status.addAll(List.copyOf(contributed));
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("Could not register Takt extension {}", entry.getDefinition(), failure);
            }
        }
        TaktStatusCommand.register(List.copyOf(status));
    }
}
