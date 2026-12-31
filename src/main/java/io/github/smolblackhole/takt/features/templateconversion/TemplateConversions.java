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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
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
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

public final class TemplateConversions implements AutoCloseable {
    private static final Logger LOGGER = LogUtils.getLogger();
    private final ZipFile archive;

    private TemplateConversions(ZipFile archive) {
        this.archive = archive;
    }

    public interface Source {
        void takt$setConversions(@Nullable TemplateConversions conversions);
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
            return prepare(file, resources, fixer, hash(rules.getBytes(StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Could not prepare pack templates, using the normal loader", failure);
            return null;
        }
    }

    public static TemplateConversions prepare(
            Path file, ResourceManager resources, DataFixer fixer, String rules)
            throws IOException {
        long start = System.nanoTime();
        var inputs = new LinkedHashMap<String, Identifier>();
        var templates =
                StructureTemplateManager.WORLD_STRUCTURE_LISTER.listMatchingResources(resources);
        for (var entry : templates.entrySet()) {
            try (var in = entry.getValue().open()) {
                inputs.putIfAbsent(hash(in.readAllBytes()), entry.getKey());
            } catch (IOException | RuntimeException failure) {
                LOGGER.warn("Could not read pack template {}", entry.getKey(), failure);
            }
        }

        Files.createDirectories(file.getParent());
        Path temp = null;
        try {
            try (var previous = open(file, rules)) {
                if (previous != null
                        && previous.size() == inputs.size()
                        && inputs.keySet().stream().allMatch(key -> read(previous, key) != null)) {
                    LOGGER.info(
                            "Reused {} pack template checks in {} ms",
                            inputs.size(),
                            elapsedMillis(start));
                } else {
                    temp = Files.createTempFile(file.getParent(), "templates-", ".tmp");
                    try (var out =
                            new ZipOutputStream(
                                    new BufferedOutputStream(Files.newOutputStream(temp)))) {
                        out.setComment(rules);
                        rebuild(out, previous, inputs, templates, fixer, start);
                    }
                }
            }
            // Close both archives before replacing the old one on Windows
            if (temp != null) {
                Files.move(
                        temp,
                        file,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            if (temp != null) {
                Files.deleteIfExists(temp);
            }
        }
        return new TemplateConversions(new ZipFile(file.toFile()));
    }

    private static void rebuild(
            ZipOutputStream out,
            @Nullable ZipFile previous,
            Map<String, Identifier> inputs,
            Map<Identifier, Resource> templates,
            DataFixer fixer,
            long start)
            throws IOException {
        int converted = 0;
        int reused = 0;
        int checked = 0;
        LOGGER.info("Checking {} distinct structure templates before world load", inputs.size());
        for (var entry : inputs.entrySet()) {
            String key = entry.getKey();
            var id = entry.getValue();
            byte[] data = previous == null ? null : read(previous, key);
            if (data != null) {
                reused++;
            } else {
                try (var input = templates.get(id).open()) {
                    byte[] source = input.readAllBytes();
                    if (!hash(source).equals(key)) {
                        continue;
                    }
                    data = convert(source, fixer);
                    if (data.length > 0) {
                        converted++;
                    }
                } catch (IOException | RuntimeException failure) {
                    LOGGER.warn("Leaving pack template {} to the normal loader", id, failure);
                    continue;
                }
            }
            store(out, key, data);
            if (++checked % 500 == 0) {
                LOGGER.info(
                        "Checked {}/{} pack templates, converted {}",
                        checked,
                        inputs.size(),
                        converted);
            }
        }
        LOGGER.info(
                "Converted {} pack templates, reused {} of {} checks in {} ms",
                converted,
                reused,
                inputs.size(),
                elapsedMillis(start));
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

    private static byte[] convert(byte[] source, DataFixer fixer) throws IOException {
        var tag =
                NbtIo.readCompressed(
                        new ByteArrayInputStream(source), NbtAccounter.unlimitedHeap());
        int version = NbtUtils.getDataVersion(tag, 500);
        if (version >= SharedConstants.getCurrentVersion().dataVersion().version()) {
            // Mark current or future inputs as checked, without storing a second copy
            return new byte[0];
        }
        var upgraded = DataFixTypes.STRUCTURE.updateToCurrentVersion(fixer, tag, version);
        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(NbtUtils.addCurrentDataVersion(upgraded), bytes);
        return bytes.toByteArray();
    }

    public InputStream resolve(InputStream original) throws IOException {
        byte[] source;
        try (original) {
            source = original.readAllBytes();
        }
        byte[] converted = read(archive, hash(source));
        return new ByteArrayInputStream(
                converted == null || converted.length == 0 ? source : converted);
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
    public void close() {
        try {
            archive.close();
        } catch (IOException failure) {
            LOGGER.warn("Could not close pack template cache", failure);
        }
    }
}
