package taktbench;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Mixin selection runs before Minecraft classes and their probe implementations may be loaded */
record ProbeSelection(List<String> samples, String replay, Set<String> mixins) {
    static final ProbeSelection ACTIVE = load();

    private record Catalog(
            List<String> samples, List<String> replays, Map<String, List<String>> mixins) {}

    private static ProbeSelection load() {
        try (var stream = ProbeSelection.class.getResourceAsStream("/taktbench-probes.json")) {
            if (stream == null) {
                throw new IllegalStateException("Missing taktbench-probes.json");
            }
            var reader = new InputStreamReader(stream, StandardCharsets.UTF_8);
            var catalog = new Gson().fromJson(reader, Catalog.class);
            return select(catalog, System.getProperty("taktbench.probes", ""));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static ProbeSelection select(Catalog catalog, String requested) {
        var selected = new HashSet<String>();
        var samples = new ArrayList<String>();
        String replay = null;
        if (!requested.isEmpty()) {
            for (String id : requested.split(",", -1)) {
                if (!selected.add(id)) {
                    throw new IllegalArgumentException("Duplicate probe " + id);
                }
                if (catalog.samples.contains(id)) {
                    samples.add(id);
                } else if (catalog.replays.contains(id)) {
                    if (replay != null) {
                        throw new IllegalArgumentException(
                                "Multiple replays " + replay + " and " + id);
                    }
                    replay = id;
                } else {
                    throw new IllegalArgumentException("Unknown probe " + id);
                }
            }
        }
        var mixins = new HashSet<String>();
        catalog.mixins.forEach(
                (name, ids) -> {
                    if (ids.contains("*") || ids.stream().anyMatch(selected::contains)) {
                        mixins.add(name);
                    }
                });
        return new ProbeSelection(List.copyOf(samples), replay, Set.copyOf(mixins));
    }
}
