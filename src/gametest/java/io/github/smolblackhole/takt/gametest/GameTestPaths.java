package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.config.TaktConfig;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.gametest.framework.GameTestHelper;

public final class GameTestPaths {
    // Sample deltas around synchronous server calls. Direct helper tests also hit these probes
    public static int borderListeners;
    public static int damageCalls;
    public static int inventorySelections;
    public static int sightChecks;
    public static int pistonResolutions;
    public static int rayLoops;
    public static int straightCurrents;

    @GameTest
    public void loadRequestedModsAndMixins(GameTestHelper helper) {
        for (var mod : new String[] {"lithium", "vmp"}) {
            boolean expected = Boolean.getBoolean("takt.test." + mod);
            helper.assertValueEqual(FabricLoader.getInstance().isModLoaded(mod), expected, mod);
            helper.assertValueEqual(enabled("integration." + mod), expected, mod + " adapter");
        }
        if (Boolean.getBoolean("takt.test.optIns")) {
            for (var feature : TaktConfig.get().features()) {
                if (feature.id().startsWith("mixin.")) {
                    helper.assertTrue(feature.enabled(), feature.id() + " " + feature.reason());
                }
            }
        }
        helper.succeed();
    }

    public static boolean enabled(String id) {
        return TaktConfig.get().features().stream()
                .filter(feature -> feature.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown feature " + id))
                .enabled();
    }
}
