package io.github.smolblackhole.takt;

import io.github.smolblackhole.takt.commands.TaktCommandRegistry;
import io.github.smolblackhole.takt.commands.TaktConfigCommand;
import io.github.smolblackhole.takt.commands.TaktStatusCommand;
import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.extensions.ExtensionRegistry;
import net.fabricmc.api.DedicatedServerModInitializer;

public final class Takt implements DedicatedServerModInitializer {
    @Override
    public void onInitializeServer() {
        var config = TaktConfig.get();
        var extensions = ExtensionRegistry.load(config);
        var commands = new TaktCommandRegistry();
        commands.add("takt", context -> TaktStatusCommand.create(config, extensions.status()));
        commands.add("takt", context -> TaktConfigCommand.create(config));
        extensions.registerCommands(commands);
        commands.install();
    }
}
