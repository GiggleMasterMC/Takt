package io.github.smolblackhole.takt.config;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class FeatureResolver {
    private static final Logger LOGGER = LoggerFactory.getLogger(FeatureResolver.class);

    private enum FeatureOverride {
        DEFAULT,
        ENABLED,
        DISABLED,
        INVALID
    }

    private FeatureResolver() {}

    static Activation resolve(
            FeatureSpec feature, String value, Predicate<String> loaded, Path configDir) {
        var override = parseOverride(value);
        if (override == FeatureOverride.INVALID) {
            LOGGER.warn(
                    "Disabling {} because its value '{}' is invalid. Expected true or false",
                    feature.id(),
                    value);
            return new Activation(State.BLOCKED, "invalid value", value, null);
        }
        if (override == FeatureOverride.DISABLED) {
            return new Activation(State.DISABLED, "config");
        }
        if (override == FeatureOverride.DEFAULT && !feature.enabledByDefault()) {
            return new Activation(State.DISABLED, "default");
        }
        for (String mod : feature.requiredMods()) {
            if (!loaded.test(mod)) {
                return new Activation(State.BLOCKED, "missing " + mod);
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
            return invalidSettings(feature, failure.getMessage());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Invalid settings loader for " + feature.id(), failure);
        }
    }

    private static Activation invalidSettings(FeatureSpec feature, String reason) {
        LOGGER.warn("Disabling {} because of invalid settings: {}", feature.id(), reason);
        return new Activation(State.BLOCKED, reason);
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
        BLOCKED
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
