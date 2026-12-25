package io.github.smolblackhole.takt.gametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionSet;

record TestCommands(CommandDispatcher<CommandSourceStack> dispatcher, CommandSourceStack operator) {
    TestCommands(MinecraftServer server, CommandDispatcher<CommandSourceStack> dispatcher) {
        this(
                dispatcher,
                server.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS));
    }

    static TestCommands live(MinecraftServer server) {
        return new TestCommands(server, server.getCommands().getDispatcher());
    }

    int run(String command) {
        try {
            return dispatcher.execute(command, operator);
        } catch (CommandSyntaxException failure) {
            throw new IllegalStateException("Could not run test command " + command, failure);
        }
    }
}
