package io.github.smolblackhole.takt.config;

import static io.github.smolblackhole.takt.config.GroupFixture.BOUNDS;
import static io.github.smolblackhole.takt.config.GroupFixture.GROUP;
import static io.github.smolblackhole.takt.config.GroupFixture.PACKAGE;
import static io.github.smolblackhole.takt.config.GroupFixture.RAYS;
import static io.github.smolblackhole.takt.config.GroupFixture.SPECS;
import static io.github.smolblackhole.takt.config.GroupFixture.configFile;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

public final class GroupedConfigTests {

    @GameTest
    public void previewKeepsStartupSelection(GameTestHelper test) throws IOException {
        var path = configFile();
        try {
            var running = new TaktConfig(path, SPECS);
            var defaults = Files.readString(path);
            test.assertTrue(defaults.contains("# " + BOUNDS + "=false"), "Opt-in default");
            test.assertTrue(defaults.contains("# " + RAYS + "=true"), "Enabled default");
            var selected = running.mixinsIn(PACKAGE);
            test.assertValueEqual(selected, List.of("Rays"), "Only the default mixin");

            var changes = BOUNDS + "=true\n" + RAYS + "=false\n";
            Files.writeString(path, changes);
            var preview = running.preview();
            test.assertTrue(preview.get(1).enabled(), "Enable bounds on restart");
            test.assertFalse(preview.get(2).enabled(), "Disable rays on restart");
            test.assertValueEqual(Files.readString(path), changes, "Preview leaves the file alone");
            test.assertTrue(running.mixinsIn(PACKAGE) == selected, "Reuse the startup list");
            test.assertTrue(running.features().get(2).enabled(), "Rays still running");

            var restarted = new TaktConfig(path, SPECS);
            test.assertValueEqual(
                    restarted.mixinsIn(PACKAGE),
                    List.of("AReference", "ZDefinition"),
                    "Both bounds mixins in index order");
        } finally {
            Files.delete(path);
        }
        test.succeed();
    }

    @GameTest
    public void parentBlocksOverridesAndDefaults(GameTestHelper test) throws IOException {
        var path = configFile();
        try {
            var running = new TaktConfig(path, SPECS);
            for (var value : List.of("false", "invalid")) {
                Files.writeString(path, BOUNDS + "=true\n" + GROUP + "=" + value);
                var preview = running.preview();
                var restarted = new TaktConfig(path, SPECS);
                test.assertTrue(restarted.mixinsIn(PACKAGE).isEmpty(), "Group disabled");
                for (var features : List.of(preview, restarted.features())) {
                    var parent = features.getFirst();
                    test.assertFalse(parent.enabled(), "Parent off");
                    test.assertValueEqual(
                            parent.invalidValue() != null,
                            value.equals("invalid"),
                            "Bad parent value");
                    for (var child : features.subList(1, features.size())) {
                        test.assertFalse(child.enabled(), child.id());
                        test.assertTrue(child.blocked(), "Parent wins over " + child.id());
                        test.assertValueEqual(
                                child.reason(), GROUP + " disabled", "Name the parent");
                    }
                }
            }
        } finally {
            Files.delete(path);
        }
        test.succeed();
    }

    @GameTest
    public void invalidChildLeavesSiblingActive(GameTestHelper test) throws IOException {
        var path = configFile();
        try {
            Files.writeString(path, GROUP + "=true\n" + BOUNDS + "=true\n" + RAYS + "=typo");
            var config = new TaktConfig(path, SPECS);
            test.assertValueEqual(
                    config.mixinsIn(PACKAGE),
                    List.of("AReference", "ZDefinition"),
                    "Only rays disabled");
            var rays = config.features().get(2);
            test.assertTrue(rays.blocked(), "Invalid child blocked");
            test.assertValueEqual(rays.invalidValue(), "typo", "Preserve the rejected value");
            Files.writeString(path, GROUP + "=true\n");
            test.assertTrue(config.preview().get(2).enabled(), "Missing override restores default");
        } finally {
            Files.delete(path);
        }
        test.succeed();
    }
}
