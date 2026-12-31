package io.github.smolblackhole.takt.features.templateconversion;

import com.mojang.datafixers.DataFixer;
import com.mojang.logging.LogUtils;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

public final class TemplateConversions implements AutoCloseable {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
    private final ExecutorService worker =
            Executors.newSingleThreadExecutor(
                    Thread.ofPlatform()
                            .name("Takt template conversion")
                            .daemon()
                            .priority(Thread.MIN_PRIORITY)
                            .factory());
    private final Path file;
    private final DataFixer fixer;
    private final String rules;
    private final TemplateHistory history;
    private volatile Budget budget = Budget.THROTTLED;
    private volatile @Nullable TemplateInputs pending;
    private volatile @Nullable ZipFile archive;
    private @Nullable Path building;

    TemplateConversions(Path file, DataFixer fixer, String rules) {
        this.file = file;
        this.fixer = fixer;
        this.rules = rules;
        history = new TemplateHistory(file);
        archive = open(file, rules);
    }

    enum Budget {
        NORMAL,
        THROTTLED,
        PAUSED;

        static Budget forTick(float mspt, boolean paused) {
            if (paused || mspt < 25) {
                return NORMAL;
            }
            return mspt <= 40 ? THROTTLED : PAUSED;
        }
    }

    public void sampleTick(float mspt, boolean paused) {
        var next = Budget.forTick(mspt, paused);
        if (next != budget) {
            budget = next;
        }
    }

    public interface Source {

        void takt$setConversions(@Nullable TemplateConversions conversions);

        @Nullable
        StructureTemplate takt$loadLayout(Identifier id);
    }

    @Nullable
    public static TemplateConversions start(ResourceManager resources, DataFixer fixer) {
        var loader = FabricLoader.getInstance();
        var file = loader.getGameDir().resolve("cache/takt/structure-templates.zip");
        var version = SharedConstants.getCurrentVersion();
        var mods =
                loader.getAllMods().stream()
                        .map(
                                mod ->
                                        mod.getMetadata().getId()
                                                + "="
                                                + mod.getMetadata()
                                                        .getVersion()
                                                        .getFriendlyString())
                        .sorted()
                        .toList();
        String rules =
                "1/"
                        + version.id()
                        + "/"
                        + version.dataVersion().version()
                        + "/"
                        + String.join("\n", mods);
        try {
            var conversions =
                    new TemplateConversions(
                            file, fixer, hash(rules.getBytes(StandardCharsets.UTF_8)));
            conversions.reload(resources);
            return conversions;
        } catch (RuntimeException failure) {
            LOGGER.warn("Could not prepare pack templates, using the normal loader", failure);
            return null;
        }
    }

    // Only the server thread touches packs. The worker sees a detached snapshot of missing bytes
    public synchronized CompletableFuture<Void> reload(ResourceManager resources) {
        if (worker.isShutdown()) {
            return CompletableFuture.completedFuture(null);
        }
        pending = null;
        long start = System.nanoTime();
        var inputs = new TemplateInputs();
        try {
            Files.createDirectories(file.getParent());
            var templates =
                    StructureTemplateManager.WORLD_STRUCTURE_LISTER.listMatchingResources(
                            resources);
            var priority = history.priority();
            for (var id : priority) {
                var resource = templates.get(id);
                if (resource != null) {
                    collect(inputs, id, resource);
                }
            }
            for (var entry : templates.entrySet()) {
                if (!priority.contains(entry.getKey())) {
                    collect(inputs, entry.getKey(), entry.getValue());
                }
            }
            if (archive != null
                    && inputs.allReused()
                    && archive.size() == 2 * inputs.entries.size()) {
                LOGGER.info(
                        "Reused {} pack template checks in {} ms",
                        inputs.entries.size(),
                        elapsedMillis(start));
                return CompletableFuture.completedFuture(null);
            }
            pending = inputs;
            LOGGER.info(
                    "Queued {} distinct structure templates in {} ms",
                    inputs.entries.size(),
                    elapsedMillis(start));
            return CompletableFuture.runAsync(() -> rebuild(inputs, start), worker);
        } catch (IOException | RuntimeException failure) {
            pending = null;
            try {
                inputs.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            LOGGER.warn("Could not prepare pack templates, using the normal loader", failure);
            return CompletableFuture.failedFuture(failure);
        }
    }

    private void collect(TemplateInputs inputs, Identifier id, Resource resource)
            throws IOException {
        byte[] source;
        try (var in = resource.open()) {
            source = in.readAllBytes();
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Could not read pack template {}", id, failure);
            return;
        }
        var key = hash(source);
        if (inputs.entries.containsKey(key)) {
            return;
        }
        if (archive != null) {
            var data = read(archive, key);
            if (data != null) {
                boolean hasLayout = read(archive, TemplateLayout.key(key)) != null;
                // Old archives only store the original input's hash for current templates
                if (hasLayout || data.length > 0) {
                    inputs.missingLayout |= !hasLayout;
                    inputs.entries.put(key, null);
                    return;
                }
            }
        }
        inputs.append(file.getParent(), key, id, source);
    }

    private void rebuild(TemplateInputs inputs, long start) {
        try (inputs) {
            Path temp;
            synchronized (this) {
                if (pending != inputs) {
                    return;
                }
                temp = Files.createTempFile(file.getParent(), "templates-", ".tmp");
                building = temp;
            }
            try {
                try (var out =
                        new ZipOutputStream(
                                new BufferedOutputStream(
                                        Files.newOutputStream(temp, StandardOpenOption.WRITE)))) {
                    out.setComment(rules);
                    writeTemplates(inputs, out, start);
                }
                publish(inputs, temp);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | RuntimeException failure) {
            if (pending == inputs) {
                LOGGER.warn("Could not prepare pack templates, using the normal loader", failure);
            }
        } finally {
            synchronized (this) {
                building = null;
                if (pending == inputs) {
                    pending = null;
                }
            }
        }
    }

    private void writeTemplates(TemplateInputs inputs, ZipOutputStream out, long start)
            throws IOException {
        int converted = 0;
        int reused = 0;
        int checked = 0;
        for (var entry : inputs.entries.entrySet()) {
            while (pending == inputs && budget == Budget.PAUSED) {
                LockSupport.parkNanos(POLL_NANOS);
            }
            if (pending != inputs) {
                return;
            }
            long before = System.nanoTime();
            String key = entry.getKey();
            String layoutKey = TemplateLayout.key(key);
            var missing = entry.getValue();
            byte[] data;
            byte[] layout;
            if (missing == null) {
                var previous = archive;
                data = previous == null ? null : read(previous, key);
                if (data == null) {
                    continue;
                }
                layout = read(previous, layoutKey);
                if (layout == null) {
                    // Reuse the upgraded NBT during migration without running the data fixer again
                    layout =
                            TemplateLayout.encode(
                                    NbtIo.readCompressed(
                                            new ByteArrayInputStream(data),
                                            NbtAccounter.unlimitedHeap()));
                }
                reused++;
            } else {
                byte[] source = inputs.read(missing);
                if (!hash(source).equals(key)) {
                    throw new IOException("Invalid snapshot for " + missing.id());
                }
                try {
                    var prepared = convert(source, fixer);
                    data = prepared.data();
                    layout = prepared.layout();
                } catch (IOException | RuntimeException failure) {
                    LOGGER.warn(
                            "Leaving pack template {} to the normal loader", missing.id(), failure);
                    continue;
                }
                if (data.length > 0) {
                    converted++;
                    if (history.priority().contains(missing.id())) {
                        inputs.publishEarly(key, data);
                    }
                }
            }
            store(out, key, data);
            store(out, layoutKey, layout);
            if (++checked % 500 == 0) {
                LOGGER.info(
                        "Checked {}/{} pack templates, converted {}",
                        checked,
                        inputs.entries.size(),
                        converted);
            }
            // At moderate load spend as much time asleep as working, checking for changes each tick
            long lastCost = System.nanoTime() - before;
            long resume = System.nanoTime() + lastCost;
            while (pending == inputs && budget == Budget.THROTTLED && lastCost > 0) {
                LockSupport.parkNanos(Math.min(POLL_NANOS, lastCost));
                lastCost = resume - System.nanoTime();
            }
        }
        LOGGER.info(
                "Converted {} pack templates, reused {} of {} checks in {} ms",
                converted,
                reused,
                inputs.entries.size(),
                elapsedMillis(start));
    }

    private synchronized void publish(TemplateInputs inputs, Path temp) throws IOException {
        if (pending != inputs) {
            return;
        }
        // Close both archives before replacing the old one on Windows
        closeArchive();
        try {
            Files.move(
                    temp,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            archive = open(file, rules);
        }
    }

    private static long elapsedMillis(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private static void store(ZipOutputStream out, String key, byte[] data) throws IOException {
        // The NBT stream is already gzip-compressed
        var member = new ZipEntry(key);
        member.setMethod(ZipEntry.STORED);
        member.setSize(data.length);
        member.setCrc(crc(data));
        out.putNextEntry(member);
        out.write(data);
        out.closeEntry();
    }

    // The caller owns a matching archive until reload or shutdown
    @SuppressWarnings("ConvertToTryWithResources")
    @Nullable
    private static ZipFile open(Path file, String rules) {
        if (Files.isRegularFile(file)) {
            try {
                var zip = new ZipFile(file.toFile());
                if (rules.equals(zip.getComment())) {
                    return zip;
                }
                zip.close();
            } catch (IOException failure) {
                LOGGER.warn("Rebuilding unreadable pack template cache", failure);
            }
        }
        return null;
    }

    private record Prepared(byte[] data, byte[] layout) {}

    private static Prepared convert(byte[] source, DataFixer fixer) throws IOException {
        var tag =
                NbtIo.readCompressed(
                        new ByteArrayInputStream(source), NbtAccounter.unlimitedHeap());
        int version = NbtUtils.getDataVersion(tag, 500);
        if (version >= SharedConstants.getCurrentVersion().dataVersion().version()) {
            // Mark current or future inputs as checked, without storing a second copy
            return new Prepared(new byte[0], TemplateLayout.encode(tag));
        }
        var upgraded = DataFixTypes.STRUCTURE.updateToCurrentVersion(fixer, tag, version);
        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(NbtUtils.addCurrentDataVersion(upgraded), bytes);
        return new Prepared(bytes.toByteArray(), TemplateLayout.encode(upgraded));
    }

    public InputStream resolve(Identifier file, InputStream original) throws IOException {
        history.record(file);
        var inputs = pending;
        var current = archive;
        if (current == null && (inputs == null || inputs.early.isEmpty())) {
            return original;
        }
        byte[] source;
        try (original) {
            source = original.readAllBytes();
        }
        var key = hash(source);
        byte[] converted = inputs == null ? null : inputs.early.get(key);
        if (converted == null && current != null) {
            converted = read(current, key);
        }
        return new ByteArrayInputStream(
                converted == null || converted.length == 0 ? source : converted);
    }

    @Nullable
    public byte[] layout(Identifier file, ResourceManager resources) throws IOException {
        var current = archive;
        if (current == null) {
            return null;
        }
        try (var stream = resources.open(file)) {
            var bytes = read(current, TemplateLayout.key(hash(stream.readAllBytes())));
            if (bytes == null || bytes.length == 0) {
                return null;
            }
            history.record(file);
            return bytes;
        }
    }

    @Nullable
    private static byte[] read(ZipFile zip, String key) {
        try {
            var entry = zip.getEntry(key);
            if (entry == null) {
                return null;
            }
            try (var input = zip.getInputStream(entry)) {
                var bytes = input.readAllBytes();
                if (crc(bytes) == entry.getCrc()) {
                    return bytes;
                }
                LOGGER.warn("Invalid checksum for pack template {}", key);
            }
        } catch (IOException | IllegalStateException failure) {
            LOGGER.warn("Could not read prepared pack template {}", key, failure);
        }
        return null;
    }

    private static long crc(byte[] data) {
        var checksum = new CRC32();
        checksum.update(data);
        return checksum.getValue();
    }

    private static String hash(byte[] source) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    @Override
    public synchronized void close() {
        if (worker.isShutdown()) {
            return;
        }
        pending = null;
        worker.shutdown();
        // Unlink unfinished output even if a data fix outlives the daemon at JVM shutdown
        if (building != null) {
            try {
                Files.deleteIfExists(building);
            } catch (IOException failure) {
                LOGGER.warn("Could not remove unfinished template cache", failure);
            }
        }
        closeArchive();
        history.save();
    }

    private void closeArchive() {
        var previous = archive;
        archive = null;
        if (previous == null) {
            return;
        }
        try {
            previous.close();
        } catch (IOException failure) {
            LOGGER.warn("Could not close pack template cache", failure);
        }
    }
}
