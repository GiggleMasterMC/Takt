package io.github.smolblackhole.takt.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

final class GroupFixture {
    static final String GROUP = "mixin.discoverygroup";
    static final String BOUNDS = GROUP + ".bounds";
    static final String RAYS = GROUP + ".rays";
    static final String PACKAGE = "discoverygroup.mixins";
    private static final List<FeatureSpec.Mixin> MIXINS =
            List.of(
                    new FeatureSpec.Mixin("AReference", BOUNDS),
                    new FeatureSpec.Mixin("Rays", RAYS),
                    new FeatureSpec.Mixin("ZDefinition", BOUNDS));
    static final List<FeatureSpec> SPECS =
            List.of(
                    new FeatureSpec(
                            GROUP, null, "Group", true, List.of(), null, PACKAGE, MIXINS,
                            List.of()),
                    child(BOUNDS, false),
                    child(RAYS, true));

    private static FeatureSpec child(String id, boolean enabled) {
        return new FeatureSpec(
                id, GROUP, id, enabled, List.of(), null, PACKAGE, List.of(), List.of());
    }

    static Path configFile() throws IOException {
        return Files.createTempFile(
                FabricLoader.getInstance().getConfigDir(), "group-", ".properties");
    }
}
