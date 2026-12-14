package io.github.smolblackhole.takt.config;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class TaktConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaktConfig.class);
    private static final TaktConfig INSTANCE = load();

    private final List<Feature> features;
    private final Set<String> activeExtensions;

    private TaktConfig(List<Feature> features) {
        this.features = features;
        activeExtensions =
                features.stream()
                        .filter(Feature::enabled)
                        .flatMap(feature -> feature.definition().extensions().stream())
                        .collect(Collectors.toUnmodifiableSet());
    }

    public static TaktConfig get() {
        return INSTANCE;
    }

    public boolean hasExtension(String className) {
        return activeExtensions.contains(className);
    }

    List<String> mixinsIn(String mixinPackage) {
        int prefixLength = mixinPackage.length() + 1;
        return features.stream()
                .filter(Feature::enabled)
                .map(Feature::definition)
                .filter(feature -> feature.mixinPackage().equals(mixinPackage))
                .flatMap(feature -> feature.mixins().stream())
                .map(name -> name.substring(prefixLength))
                .toList();
    }

    public String status() {
        return features.stream()
                .map(feature -> feature.definition().id() + "=" + feature.state().label)
                .collect(Collectors.joining(" | ", "Takt features: ", ""));
    }

    private static TaktConfig load() {
        var loader = FabricLoader.getInstance();
        var path = loader.getConfigDir().resolve("takt.properties");
        var resource = TaktConfig.class.getResourceAsStream("/takt-features.json");
        if (resource == null) {
            throw new IllegalStateException("Takt's generated feature metadata is missing");
        }
        try (var reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
            var definitions = new Gson().fromJson(reader, Definition[].class);
            var overrides = readOverrides(path, definitions);
            var features =
                    Arrays.stream(definitions)
                            .map(definition -> resolve(definition, overrides, loader))
                            .toList();
            return new TaktConfig(features);
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Could not load Takt configuration from " + path, failure);
        }
    }

    private static Properties readOverrides(Path path, Definition[] definitions)
            throws IOException {
        if (Files.notExists(path)) {
            Files.createDirectories(path.getParent());
            var template = new StringBuilder("# Uncomment an option to override its default\n");
            template.append("# Restart the server after changing an option\n");
            for (var definition : definitions) {
                template.append('\n');
                definition
                        .description()
                        .lines()
                        .forEach(line -> template.append("# ").append(line).append('\n'));
                template.append("# ")
                        .append(definition.id())
                        .append('=')
                        .append(definition.enabledByDefault())
                        .append('\n');
            }
            try {
                Files.writeString(
                        path, template, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            } catch (FileAlreadyExistsException ignored) {
                // Another server sharing the directory created it first
            }
        }
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(path)) {
            properties.load(reader);
        }
        return properties;
    }

    private static Feature resolve(
            Definition definition, Properties overrides, FabricLoader loader) {
        String mod = definition.requiredMod();
        if (mod != null && !loader.isModLoaded(mod)) {
            return new Feature(definition, State.MISSING_MOD);
        }
        String value = overrides.getProperty(definition.id());
        if (value != null) {
            switch (value.strip()) {
                case "true" -> {
                    return new Feature(definition, State.ENABLED_BY_CONFIG);
                }
                case "false" -> {
                    return new Feature(definition, State.DISABLED_BY_CONFIG);
                }
                default ->
                        LOGGER.warn(
                                "Expected true or false for {}; using its default",
                                definition.id());
            }
        }
        var state =
                definition.enabledByDefault()
                        ? State.ENABLED_BY_DEFAULT
                        : State.DISABLED_BY_DEFAULT;
        return new Feature(definition, state);
    }

    private record Definition(
            String id,
            String description,
            boolean enabledByDefault,
            String requiredMod,
            String mixinPackage,
            List<String> mixins,
            List<String> extensions) {}

    private record Feature(Definition definition, State state) {
        boolean enabled() {
            return state.enabled;
        }
    }

    private enum State {
        ENABLED_BY_DEFAULT(true, "on"),
        DISABLED_BY_DEFAULT(false, "off (default)"),
        ENABLED_BY_CONFIG(true, "on (config)"),
        DISABLED_BY_CONFIG(false, "off (config)"),
        MISSING_MOD(false, "off (mod absent)");

        private final boolean enabled;
        private final String label;

        State(boolean enabled, String label) {
            this.enabled = enabled;
            this.label = label;
        }
    }
}
