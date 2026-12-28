package io.github.smolblackhole.takt.config;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

public final class IntegrationTests {
    @GameTest
    public void gateGroupedAdaptersIndependently(GameTestHelper test) throws IOException {
        var specs = new ArrayList<FeatureSpec>();
        specs.add(adapter("fabricloader"));
        specs.add(adapter("lithium"));
        specs.addAll(GroupFixture.SPECS);
        var path = GroupFixture.configFile();
        try {
            var all = List.of("Bounds", "Rays", "Standalone");
            var both = GroupFixture.BOUNDS + "=true\n";
            Files.writeString(path, both + "integration.lithium=true");
            var config = new TaktConfig(path, specs);
            test.assertValueEqual(config.mixinsIn("fabricloader.mixins"), all, "Loaded adapter");
            boolean lithium = Boolean.getBoolean("takt.test.lithium");
            test.assertValueEqual(
                    config.mixinsIn("lithium.mixins"),
                    lithium ? all : List.of(),
                    "Explicit true still requires the mod");
            test.assertValueEqual(
                    config.features().get(1).reason(),
                    lithium ? "config" : "missing lithium",
                    "Mod requirement");

            Files.writeString(path, both + "integration.fabricloader=false");
            config = new TaktConfig(path, specs);
            test.assertTrue(config.mixinsIn("fabricloader.mixins").isEmpty(), "Adapter disabled");
            test.assertValueEqual(
                    config.mixinsIn("lithium.mixins"),
                    lithium ? all : List.of(),
                    "Unrelated adapter keeps its own switch");
            test.assertValueEqual(
                    config.mixinsIn(GroupFixture.PACKAGE).size(),
                    3,
                    "Adapter switch leaves core mixins alone");

            Files.writeString(path, both + GroupFixture.RAYS + "=false");
            config = new TaktConfig(path, specs);
            test.assertValueEqual(
                    config.mixinsIn("fabricloader.mixins"),
                    List.of("Bounds", "Standalone"),
                    "Disable only the rays adapter");

            Files.writeString(path, both + GroupFixture.GROUP + "=false");
            config = new TaktConfig(path, specs);
            test.assertValueEqual(
                    config.mixinsIn("fabricloader.mixins"),
                    List.of("Standalone"),
                    "Parent overrides explicit child and default");
        } finally {
            Files.delete(path);
        }
        test.succeed();
    }

    private static FeatureSpec adapter(String mod) {
        var id = "integration." + mod;
        var mixins =
                List.of(
                        new FeatureSpec.Mixin("Bounds", GroupFixture.BOUNDS),
                        new FeatureSpec.Mixin("Rays", GroupFixture.RAYS),
                        new FeatureSpec.Mixin("Standalone", id));
        return new FeatureSpec(
                id, null, mod, true, List.of(mod), null, mod + ".mixins", mixins, List.of());
    }

    @GameTest
    public void requireBothIntegrationAndFeature(GameTestHelper helper) {
        var adapter = "integration.lithium";
        var rays = "mixin.tnt.rays";
        var contacts = "mixin.blockcontacts";
        var mixins =
                List.of(
                        new FeatureSpec.Mixin("contacts", contacts),
                        new FeatureSpec.Mixin("rays", rays));
        var spec =
                new FeatureSpec(
                        adapter,
                        null,
                        "",
                        true,
                        List.of("lithium"),
                        null,
                        "mixins",
                        mixins,
                        List.of());
        helper.assertTrue(
                spec.activeMixins(Set.of(rays, contacts)).isEmpty(),
                "Missing or disabled integration");
        helper.assertTrue(spec.activeMixins(Set.of(adapter)).isEmpty(), "Disabled features");
        helper.assertValueEqual(
                spec.activeMixins(Set.of(adapter, rays)), List.of("rays"), "Only rays enabled");
        helper.assertValueEqual(
                spec.activeMixins(Set.of(adapter, rays, contacts)),
                List.of("contacts", "rays"),
                "Adapter order");
        helper.succeed();
    }
}
