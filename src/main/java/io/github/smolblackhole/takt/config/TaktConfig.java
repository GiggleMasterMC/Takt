package io.github.smolblackhole.takt.config;

import com.google.gson.Gson;
import io.github.smolblackhole.takt.config.FeatureResolver.Activation;
import io.github.smolblackhole.takt.config.FeatureResolver.State;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TaktConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger(TaktConfig.class);
    private static final TaktConfig INSTANCE = load();

    private final Path path;
    private final List<FeatureSpec> specs;
    private final List<Feature> startup;
    private final Set<String> activeExtensions;
    private final Map<String, List<String>> activeMixins;

    TaktConfig(Path path, List<FeatureSpec> specs) throws IOException {
        this.path = path;
        this.specs = List.copyOf(specs);
        var selection = resolve(true);
        startup = selection.features();
        var extensions = new HashSet<String>();
        var mixins = new HashMap<String, List<String>>();
        for (var feature : startup) {
            if (!feature.enabled()) {
                warnIfInvalid(feature);
                continue;
            }
            var spec = feature.spec;
            extensions.addAll(spec.extensions());
            // Only the owner lists mixins. Children share its package
            if (!spec.mixins().isEmpty()) {
                mixins.put(spec.mixinPackage(), spec.activeMixins(selection.enabled()));
            }
        }
        activeExtensions = Set.copyOf(extensions);
        activeMixins = Map.copyOf(mixins);
    }

    private static void warnIfInvalid(Feature feature) {
        if (feature.activation.state() != State.INVALID) {
            return;
        }
        if (feature.invalidValue() == null) {
            LOGGER.warn(
                    "Disabling {} because of invalid settings: {}", feature.id(), feature.reason());
            return;
        }
        LOGGER.warn(
                "Disabling {} because its value '{}' is invalid. Expected true or false",
                feature.id(),
                feature.invalidValue());
    }

    public static TaktConfig get() {
        return INSTANCE;
    }

    public boolean hasExtension(String className) {
        return activeExtensions.contains(className);
    }

    List<String> mixinsIn(String mixinPackage) {
        return activeMixins.getOrDefault(mixinPackage, List.of());
    }

    public List<Feature> features() {
        return startup;
    }

    public <T extends RuleSettings> T settings(Class<T> type) {
        for (var feature : startup) {
            var settings = feature.activation.settings();
            if (type.isInstance(settings)) {
                return type.cast(settings);
            }
        }
        throw new IllegalStateException("No active settings for " + type.getName());
    }

    public List<Feature> preview() throws IOException {
        return resolve(false).features();
    }

    private record Selection(List<Feature> features, Set<String> enabled) {}

    private Selection resolve(boolean appendOptions) throws IOException {
        var overrides = ConfigFile.read(path, specs, appendOptions);
        var loader = FabricLoader.getInstance();
        var resolved = new ArrayList<Feature>(specs.size());
        var enabled = new HashSet<String>();
        // Gradle sorts by full ID, so a group always precedes its children
        for (var spec : specs) {
            var value = overrides.getProperty(spec.id());
            var activation =
                    FeatureResolver.resolve(
                            spec, value, enabled, loader::isModLoaded, path.getParent());
            resolved.add(new Feature(spec, activation));
            if (activation.enabled()) {
                enabled.add(spec.id());
            }
        }
        return new Selection(List.copyOf(resolved), enabled);
    }

    private static TaktConfig load() {
        var path = FabricLoader.getInstance().getConfigDir().resolve("takt.properties");
        var resource = TaktConfig.class.getResourceAsStream("/takt-features.json");
        if (resource == null) {
            throw new IllegalStateException("Takt's generated feature metadata is missing");
        }
        try (var reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
            var specs = List.of(new Gson().fromJson(reader, FeatureSpec[].class));
            return new TaktConfig(path, specs);
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Could not load Takt configuration from " + path, failure);
        }
    }

    public static final class Feature {
        private final FeatureSpec spec;
        private final Activation activation;

        private Feature(FeatureSpec spec, Activation activation) {
            this.spec = spec;
            this.activation = activation;
        }

        public String id() {
            return spec.id();
        }

        public String parent() {
            return spec.parent();
        }

        public String description() {
            return spec.description();
        }

        public boolean enabled() {
            return activation.enabled();
        }

        public String reason() {
            return activation.reason();
        }

        public String invalidValue() {
            return activation.invalidValue();
        }

        public boolean settingsChanged(Feature next) {
            return !Objects.equals(activation.settings(), next.activation.settings());
        }

        public boolean blocked() {
            return switch (activation.state()) {
                case PARENT_DISABLED, MISSING_MOD, INVALID -> true;
                case ENABLED, DISABLED -> false;
            };
        }
    }
}
