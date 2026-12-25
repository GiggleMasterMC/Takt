package io.github.smolblackhole.takt.config;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;

final class ConfigFile {

    private static final Pattern COMMENTED_KEY =
            Pattern.compile("^\\s*[#!]\\s*([^\\s=:]+)\\s*[=:]");

    private ConfigFile() {}

    static Properties read(Path path, List<FeatureSpec> features, boolean appendOptions)
            throws IOException {
        var content = Files.notExists(path) ? "" : Files.readString(path);
        var properties = new Properties();
        properties.load(new StringReader(content));
        if (appendOptions) {
            appendMissing(path, content, properties, features);
        }
        return properties;
    }

    private static void appendMissing(
            Path path, String content, Properties properties, List<FeatureSpec> features)
            throws IOException {
        var known = new HashSet<>(properties.stringPropertyNames());
        content.lines()
                .forEach(
                        line -> {
                            var match = COMMENTED_KEY.matcher(line);
                            if (match.find()) {
                                known.add(match.group(1));
                            }
                        });

        var additions = new StringBuilder();
        for (var feature : features) {
            if (known.contains(feature.id())) {
                continue;
            }
            additions.append('\n');
            feature.description()
                    .lines()
                    .forEach(line -> additions.append("# ").append(line).append('\n'));
            additions
                    .append("# ")
                    .append(feature.id())
                    .append('=')
                    .append(feature.enabledByDefault())
                    .append('\n');
        }
        if (additions.isEmpty()) {
            return;
        }
        if (content.isEmpty()) {
            additions.insert(
                    0,
                    """
                                # Uncomment an option to override its default
                                # Restart the server after changing an option
                                """);
        } else if (!content.endsWith("\n") && !content.endsWith("\r")) {
            additions.insert(0, '\n');
        }
        Files.createDirectories(path.getParent());
        Files.writeString(path, additions, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
