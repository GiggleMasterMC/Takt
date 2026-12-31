package io.github.smolblackhole.takt.features.templateconversion;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;

/** Rank actual pack loads across restarts, independently of conversion rules and template bytes */
final class TemplateHistory {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int PRIORITY_LIMIT = 256;
    private static final int TRACKED_LIMIT = 16_384;
    private static final int POINTS_PER_LOAD = 16;
    private final Map<Identifier, Integer> loads = new LinkedHashMap<>();
    private final Map<Identifier, Integer> previous = new LinkedHashMap<>();
    private final Path file;

    TemplateHistory(Path archive) {
        file = archive.resolveSibling(archive.getFileName() + ".hot");
        if (Files.isRegularFile(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                for (int i = 0; i < PRIORITY_LIMIT; i++) {
                    var line = reader.readLine();
                    if (line == null) {
                        break;
                    }
                    int space = line.indexOf(' ');
                    if (space <= 0) {
                        continue;
                    }
                    var id = Identifier.tryParse(line.substring(space + 1));
                    try {
                        int score = Integer.parseInt(line, 0, space, 10);
                        if (id != null && score > 0) {
                            previous.put(id, score);
                        }
                    } catch (NumberFormatException ignored) {
                        // Ignore a malformed hint independently of the cache
                    }
                }
            } catch (IOException failure) {
                LOGGER.warn("Could not read pack template priorities", failure);
            }
        }
    }

    Set<Identifier> priority() {
        return previous.keySet();
    }

    synchronized void record(Identifier id) {
        if (loads.size() < TRACKED_LIMIT || loads.containsKey(id)) {
            loads.merge(id, POINTS_PER_LOAD, Integer::sum);
        }
    }

    synchronized void save() {
        if (loads.isEmpty()) {
            return;
        }
        // Halve past scores each run. Stable sorting breaks ties in current first-load order
        previous.forEach(
                (id, score) -> {
                    if (score > 1) {
                        loads.merge(id, score / 2, Integer::sum);
                    }
                });
        var hot =
                loads.entrySet().stream()
                        .sorted(Map.Entry.<Identifier, Integer>comparingByValue().reversed())
                        .limit(PRIORITY_LIMIT)
                        .map(entry -> entry.getValue() + " " + entry.getKey())
                        .toList();
        try {
            Files.write(file, hot);
        } catch (IOException failure) {
            LOGGER.warn("Could not save pack template priorities", failure);
        }
    }
}
