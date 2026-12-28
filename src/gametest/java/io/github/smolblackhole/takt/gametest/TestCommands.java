package io.github.smolblackhole.takt.gametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionSet;

public record TestCommands(
        CommandDispatcher<CommandSourceStack> dispatcher, CommandSourceStack operator) {
    public TestCommands(MinecraftServer server, CommandDispatcher<CommandSourceStack> dispatcher) {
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

    public List<String> output(String command) {
        var messages = new Messages(new ArrayList<>());
        new TestCommands(dispatcher, operator.withSource(messages)).run(command);
        return messages.lines();
    }

    private record Messages(List<String> lines) implements CommandSource {
        @Override
        public void sendSystemMessage(Component message) {
            lines.add(message.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }
}
