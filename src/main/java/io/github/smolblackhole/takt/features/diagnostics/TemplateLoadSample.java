package io.github.smolblackhole.takt.features.diagnostics;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/** Counts completed cache-miss loads, including work on generation threads */
public final class TemplateLoadSample {
    private static final int MAX_TEMPLATES = 4096;
    private static final ScopedValue<Load> CURRENT_LOAD = ScopedValue.newInstance();

    private final Source source;
    private final Map<Identifier, Counts> byTemplate = new HashMap<>();
    private long loads;
    private long unsuccessful;
    private long conversions;
    private long unlistedAttempts;
    private long reloads;
    private long removals;
    private boolean closed;

    TemplateLoadSample(Source source) {
        this.source = source;
        source.takt$setTemplateLoadSample(this);
    }

    public Optional<StructureTemplate> observe(
            Identifier id, Supplier<Optional<StructureTemplate>> original) {
        var load = new Load(id);
        try {
            var result = ScopedValue.where(CURRENT_LOAD, load).call(original::get);
            load.success = result.isPresent();
            return result;
        } finally {
            record(load);
        }
    }

    public static void recordConversion() {
        if (CURRENT_LOAD.isBound()) {
            CURRENT_LOAD.get().conversions++;
        }
    }

    public synchronized void recordReload() {
        if (!closed) {
            reloads++;
        }
    }

    public synchronized void recordRemoval() {
        if (!closed) {
            removals++;
        }
    }

    synchronized void close() {
        closed = true;
        source.takt$setTemplateLoadSample(null);
    }

    Report report() {
        var templates =
                byTemplate.entrySet().stream()
                        .map(entry -> entry.getValue().describe(entry.getKey()))
                        .sorted(
                                Comparator.comparingLong(Template::loads)
                                        .reversed()
                                        .thenComparing(Template::id))
                        .toList();
        return new Report(
                loads, unsuccessful, conversions, unlistedAttempts, reloads, removals, templates);
    }

    private synchronized void record(Load load) {
        // A worker can finish after the tick sampler has already closed the window
        if (closed) {
            return;
        }
        if (load.success) {
            loads++;
        } else {
            unsuccessful++;
        }
        conversions += load.conversions;
        var counts = byTemplate.get(load.template);
        if (counts == null) {
            if (byTemplate.size() == MAX_TEMPLATES) {
                unlistedAttempts++;
                return;
            }
            counts = new Counts();
            byTemplate.put(load.template, counts);
        }
        if (load.success) {
            counts.loads++;
        } else {
            counts.unsuccessful++;
        }
        counts.conversions += load.conversions;
    }

    public interface Source {
        void takt$setTemplateLoadSample(TemplateLoadSample sample);
    }

    public record Template(Identifier id, long loads, long unsuccessful, long conversions) {}

    public record Report(
            long loads,
            long unsuccessful,
            long conversions,
            long unlistedAttempts,
            long reloads,
            long removals,
            List<Template> templates) {}

    private static final class Load {
        private final Identifier template;
        private boolean success;
        private long conversions;

        private Load(Identifier template) {
            this.template = template;
        }
    }

    private static final class Counts {
        private long loads;
        private long unsuccessful;
        private long conversions;

        private Template describe(Identifier id) {
            return new Template(id, loads, unsuccessful, conversions);
        }
    }
}
