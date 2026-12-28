package io.github.smolblackhole.takt.config;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.Predicate;

final class FeatureResolver {
    private enum FeatureOverride {
        DEFAULT,
        ENABLED,
        DISABLED,
        INVALID
    }

    private FeatureResolver() {}

    static Activation resolve(
            FeatureSpec feature,
            String value,
            Set<String> enabled,
            Predicate<String> loaded,
            Path configDir) {
        var override = parseOverride(value);
        if (override == FeatureOverride.INVALID) {
            return new Activation(State.INVALID, "invalid value", value, null);
        }
        if (feature.parent() != null && !enabled.contains(feature.parent())) {
            return new Activation(State.PARENT_DISABLED, feature.parent() + " disabled");
        }
        if (override == FeatureOverride.DISABLED) {
            return new Activation(State.DISABLED, "config");
        }
        if (override == FeatureOverride.DEFAULT && !feature.enabledByDefault()) {
            return new Activation(State.DISABLED, "default");
        }
        for (String mod : feature.requiredMods()) {
            if (!loaded.test(mod)) {
                return new Activation(State.MISSING_MOD, "missing " + mod);
            }
        }
        var reason = override == FeatureOverride.ENABLED ? "config" : "default";
        if (feature.settingsLoader() == null) {
            return new Activation(State.ENABLED, reason);
        }
        try {
            var loader =
                    Class.forName(feature.settingsLoader()).asSubclass(RuleSettings.Loader.class);
            var settings = loader.getConstructor().newInstance().load(configDir);
            return new Activation(State.ENABLED, reason, null, settings);
        } catch (IOException | IllegalArgumentException failure) {
            return new Activation(State.INVALID, failure.getMessage());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Invalid settings loader for " + feature.id(), failure);
        }
    }

    private static FeatureOverride parseOverride(String value) {
        if (value == null) {
            return FeatureOverride.DEFAULT;
        }
        return switch (value.strip()) {
            case "true" -> FeatureOverride.ENABLED;
            case "false" -> FeatureOverride.DISABLED;
            default -> FeatureOverride.INVALID;
        };
    }

    enum State {
        ENABLED,
        DISABLED,
        PARENT_DISABLED,
        MISSING_MOD,
        INVALID
    }

    record Activation(State state, String reason, String invalidValue, RuleSettings settings) {
        Activation(State state, String reason) {
            this(state, reason, null, null);
        }

        boolean enabled() {
            return state == State.ENABLED;
        }
    }
}
