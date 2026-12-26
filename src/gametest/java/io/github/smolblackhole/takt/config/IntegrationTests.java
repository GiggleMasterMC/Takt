package io.github.smolblackhole.takt.config;

import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

public final class IntegrationTests {
    @GameTest
    public void requireBothIntegrationAndFeature(GameTestHelper helper) {
        var adapter = "integration.lithium";
        var rays = "mixin.explosionrays";
        var contacts = "mixin.blockcontacts";
        var mixins =
                List.of(
                        new FeatureSpec.Mixin("contacts", contacts),
                        new FeatureSpec.Mixin("rays", rays));
        var spec =
                new FeatureSpec(
                        adapter, "", true, List.of("lithium"), "", "mixins", mixins, List.of());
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
