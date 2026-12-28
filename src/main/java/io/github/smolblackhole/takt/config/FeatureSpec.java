package io.github.smolblackhole.takt.config;

import java.util.List;
import java.util.Set;

record FeatureSpec(
        String id,
        String parent,
        String description,
        boolean enabledByDefault,
        List<String> requiredMods,
        String settingsLoader,
        String mixinPackage,
        List<Mixin> mixins,
        List<String> extensions) {
    record Mixin(String name, String feature) {}

    List<String> activeMixins(Set<String> enabled) {
        if (!enabled.contains(id)) {
            return List.of();
        }
        return mixins.stream()
                .filter(mixin -> enabled.contains(mixin.feature()))
                .map(Mixin::name)
                .toList();
    }

    FeatureSpec {
        requiredMods = List.copyOf(requiredMods);
        mixins = List.copyOf(mixins);
        extensions = List.copyOf(extensions);
    }
}
