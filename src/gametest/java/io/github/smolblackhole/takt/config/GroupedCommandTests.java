package io.github.smolblackhole.takt.config;

import static io.github.smolblackhole.takt.config.GroupFixture.BOUNDS;
import static io.github.smolblackhole.takt.config.GroupFixture.GROUP;
import static io.github.smolblackhole.takt.config.GroupFixture.RAYS;

import com.mojang.brigadier.CommandDispatcher;
import io.github.smolblackhole.takt.commands.TaktCommandRegistry;
import io.github.smolblackhole.takt.commands.TaktConfigCommand;
import io.github.smolblackhole.takt.commands.TaktStatusCommand;
import io.github.smolblackhole.takt.gametest.TestCommands;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTestHelper;

public final class GroupedCommandTests {
    private static TestCommands commands(GameTestHelper test, Path path) throws IOException {
        var config = new TaktConfig(path, GroupFixture.SPECS);
        var registry = new TaktCommandRegistry();
        registry.add("takt", context -> TaktStatusCommand.create(config, List.of()));
        registry.add("takt", context -> TaktConfigCommand.create(config));
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        var server = test.getLevel().getServer();
        registry.register(dispatcher, Commands.createValidationContext(server.registryAccess()));
        return new TestCommands(server, dispatcher);
    }

    @GameTest
    public void showGroupedStatusAndFilters(GameTestHelper test) throws IOException {
        var path = GroupFixture.configFile();
        try {
            var commands = commands(test, path);
            var group = "[1/2] " + GROUP + "=on (default)";
            var bounds = BOUNDS + "=off (default)";
            var rays = RAYS + "=on (default)";
            test.assertValueEqual(
                    commands.output("takt status"),
                    List.of(
                            "Takt features | 2 active, 1 inactive",
                            group,
                            "  " + bounds,
                            "  " + rays),
                    "One status per ID in index order");
            test.assertValueEqual(
                    commands.output("takt status active"),
                    List.of("Takt active | 2 active, 0 inactive", group, "  " + rays),
                    "Active only");
            test.assertValueEqual(
                    commands.output("takt status inactive"),
                    List.of("Takt inactive | 0 active, 1 inactive", bounds),
                    "No active parent in inactive list");
            test.assertValueEqual(
                    commands.output("takt status " + GROUP),
                    List.of(group, "Group", "  " + bounds, "  " + rays),
                    "Group detail");
            test.assertValueEqual(
                    commands.output("takt status " + RAYS),
                    List.of(rays, RAYS),
                    "Single child detail");
        } finally {
            Files.delete(path);
        }
        test.succeed();
    }

    @GameTest
    public void previewGroupedChangesWithoutApplyingThem(GameTestHelper test) throws IOException {
        var path = GroupFixture.configFile();
        try {
            var commands = commands(test, path);
            var check = "takt config check";
            var header = "Takt next restart";
            test.assertValueEqual(
                    commands.output(check), List.of("No pending changes"), "Defaults");
            Files.writeString(path, BOUNDS + "=true");
            test.assertValueEqual(
                    commands.output(check),
                    List.of(header, "[2/2] " + GROUP, "  " + BOUNDS + " off -> on (config)"),
                    "One child changed");
            Files.writeString(path, GROUP + "=false\n" + BOUNDS + "=true");
            test.assertValueEqual(
                    commands.output(check),
                    List.of(
                            header,
                            "[0/2] " + GROUP + " on -> off (config)",
                            "  " + BOUNDS + " off -> off (" + GROUP + " disabled)",
                            "  " + RAYS + " on -> off (" + GROUP + " disabled)"),
                    "Parent overrides both children");
            Files.writeString(path, RAYS + "=oops");
            test.assertValueEqual(
                    commands.output(check),
                    List.of(
                            header,
                            "[0/2] " + GROUP,
                            "  " + RAYS + " on -> off (Invalid value \"oops\")"),
                    "Report the invalid child under the unchanged group");
            test.assertValueEqual(
                    commands.output("takt status " + RAYS).getFirst(),
                    RAYS + "=on (default)",
                    "Preview leaves status alone");
        } finally {
            Files.delete(path);
        }
        test.succeed();
    }
}
