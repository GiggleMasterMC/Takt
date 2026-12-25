package io.github.smolblackhole.takt.config;

import java.util.List;

record FeatureSpec(
        String id,
        String description,
        boolean enabledByDefault,
        List<String> requiredMods,
        String settingsLoader,
        String mixinPackage,
        List<String> mixins,
        List<String> extensions) {
    FeatureSpec {
        requiredMods = List.copyOf(requiredMods);
        mixins = List.copyOf(mixins);
        extensions = List.copyOf(extensions);
    }
}
