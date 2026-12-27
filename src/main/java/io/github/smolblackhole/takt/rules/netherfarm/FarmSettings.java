package io.github.smolblackhole.takt.rules.netherfarm;

import io.github.smolblackhole.takt.config.RuleSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.regex.Pattern;

public record FarmSettings(List<Station> stations) implements RuleSettings {
    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    public FarmSettings {
        stations = List.copyOf(stations);
    }

    public static final class Loader implements RuleSettings.Loader {
        @Override
        public FarmSettings load(Path configDir) throws IOException {
            var directory = configDir.resolve("takt/farms");
            if (!Files.isDirectory(directory)) {
                throw new IllegalArgumentException("missing takt/farms directory");
            }
            var stations = new ArrayList<Station>();
            try (var files = Files.list(directory)) {
                for (var file :
                        files.filter(path -> path.toString().endsWith(".properties"))
                                .sorted()
                                .toList()) {
                    stations.add(readStation(file));
                }
            }
            if (stations.isEmpty()) {
                throw new IllegalArgumentException("no farm settings in takt/farms");
            }
            return new FarmSettings(stations);
        }

        private static Station readStation(Path file) throws IOException {
            var properties = new Properties();
            try (var reader = Files.newBufferedReader(file)) {
                properties.load(reader);
                return parse(properties);
            } catch (IllegalArgumentException failure) {
                throw new IllegalArgumentException(
                        file.getFileName() + ": " + failure.getMessage(), failure);
            }
        }
    }

    public record Station(
            String dimension, int centerX, int centerZ, OptionalInt roofY, int belowRoofPercent) {
        static final int RADIUS = 16;
        // Minecraft 26.3 build limits, available before registry bootstrap
        private static final int MIN_Y = -2032;
        private static final int MAX_Y = 2031;
        private static final int MAX_CENTER = 30_000_000 - RADIUS;

        public Station {
            validateCenter("centerX", centerX);
            validateCenter("centerZ", centerZ);
            if (belowRoofPercent < 0 || belowRoofPercent > 100) {
                throw new IllegalArgumentException("belowRoofPercent outside 0..100");
            }
            if (roofY.isPresent()) {
                int y = roofY.getAsInt();
                if (y < MIN_Y || y >= MAX_Y) {
                    throw new IllegalArgumentException("roofY outside build height");
                }
            }
        }

        private static void validateCenter(String key, int value) {
            if (value < -MAX_CENTER || value > MAX_CENTER) {
                throw new IllegalArgumentException(key + " outside station bounds");
            }
        }
    }

    public static Station parse(Properties properties) {
        var dimension = required(properties, "dimension");
        if (!DIMENSION.matcher(dimension).matches()) {
            throw new IllegalArgumentException("invalid dimension");
        }
        var roof = required(properties, "roofY");
        return new Station(
                dimension,
                integer(properties, "centerX"),
                integer(properties, "centerZ"),
                roof.equals("auto")
                        ? OptionalInt.empty()
                        : OptionalInt.of(parseInteger("roofY", roof)),
                integer(properties, "belowRoofPercent"));
    }

    private static String required(Properties properties, String key) {
        var value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("missing " + key);
        }
        return value.strip();
    }

    private static int integer(Properties properties, String key) {
        return parseInteger(key, required(properties, key));
    }

    private static int parseInteger(String key, String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("invalid " + key, failure);
        }
    }
}
