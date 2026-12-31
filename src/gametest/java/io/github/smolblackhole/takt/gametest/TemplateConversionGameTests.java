package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.templateconversion.TemplateConversions;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.SharedConstants;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.LevelResource;

public final class TemplateConversionGameTests {
    private static final Identifier FILE =
            Identifier.withDefaultNamespace("structure/ancient_city/structures/barracks.nbt");
    private static final int OLD = 4325;

    @GameTest
    public void restoresConvertedTemplateAndChecksActiveBytes(GameTestHelper test)
            throws IOException {
        var server = test.getLevel().getServer();
        var file = cacheFile(server);
        try (var pack = new Pack(server.getResourceManager())) {
            byte[] original = pack.bytes;
            var expected =
                    DataFixTypes.STRUCTURE.updateToCurrentVersion(
                            server.getFixerUpper(), decode(original), OLD);
            NbtUtils.addCurrentDataVersion(expected);
            try (var cache =
                    TemplateConversions.prepare(file, pack, server.getFixerUpper(), "first")) {
                test.assertValueEqual(
                        decode(resolve(cache, original)),
                        expected,
                        "Full converted NBT including block order");
                pack.bytes = encode(NbtUtils.addDataVersion(new CompoundTag(), OLD));
                test.assertTrue(
                        Arrays.equals(resolve(cache, pack.bytes), pack.bytes),
                        "New bytes after reload use the original loader");
            }
            pack.bytes = original;
            pack.opens = 0;
            try (var cache =
                    TemplateConversions.prepare(file, pack, server.getFixerUpper(), "first")) {
                test.assertValueEqual(pack.opens, 1, "A restart reads only the source fingerprint");
                test.assertValueEqual(
                        decode(resolve(cache, original)), expected, "Persistent conversion");
            }
            pack.opens = 0;
            try (var cache =
                    TemplateConversions.prepare(file, pack, server.getFixerUpper(), "changed")) {
                test.assertValueEqual(pack.opens, 2, "Changed conversion rules require a rebuild");
                test.assertValueEqual(decode(resolve(cache, original)), expected, "Rebuilt result");
            }
        } finally {
            Files.deleteIfExists(file);
        }
        test.succeed();
    }

    @GameTest
    public void repairsCorruptionAndLeavesNewerTemplatesAlone(GameTestHelper test)
            throws IOException {
        var server = test.getLevel().getServer();
        var file = cacheFile(server);
        try (var pack = new Pack(server.getResourceManager())) {
            byte[] converted;
            try (var cache =
                    TemplateConversions.prepare(file, pack, server.getFixerUpper(), "rules")) {
                converted = resolve(cache, pack.bytes);
            }
            byte[] damaged = Files.readAllBytes(file);
            // Flip a byte in the sole stored member, leaving the ZIP directory intact
            int offset = 30 + (damaged[26] & 255) + (damaged[28] & 255);
            damaged[offset] ^= 1;
            Files.write(file, damaged);
            pack.opens = 0;
            try (var cache =
                    TemplateConversions.prepare(file, pack, server.getFixerUpper(), "rules")) {
                test.assertValueEqual(pack.opens, 2, "Read the source again for a damaged member");
                test.assertValueEqual(
                        decode(resolve(cache, pack.bytes)), decode(converted), "Repaired NBT");
            }
            int current = SharedConstants.getCurrentVersion().dataVersion().version();
            for (int version : new int[] {current, current + 1}) {
                pack.bytes = encode(NbtUtils.addDataVersion(new CompoundTag(), version));
                try (var cache =
                        TemplateConversions.prepare(file, pack, server.getFixerUpper(), "rules")) {
                    test.assertTrue(
                            Arrays.equals(pack.bytes, resolve(cache, pack.bytes)),
                            "Keep bytes for version " + version);
                    test.assertTrue(
                            Arrays.equals(converted, resolve(cache, converted)),
                            "Unlisted input stays untouched");
                }
            }
        } finally {
            Files.deleteIfExists(file);
        }
        test.succeed();
    }

    private static Path cacheFile(MinecraftServer server) throws IOException {
        var file =
                Files.createTempFile(
                        server.getWorldPath(LevelResource.ROOT), "template-test-", ".zip");
        Files.delete(file);
        return file;
    }

    private static byte[] resolve(TemplateConversions conversions, byte[] input)
            throws IOException {
        try (var stream = conversions.resolve(new ByteArrayInputStream(input))) {
            return stream.readAllBytes();
        }
    }

    private static CompoundTag decode(byte[] bytes) throws IOException {
        return NbtIo.readCompressed(new ByteArrayInputStream(bytes), NbtAccounter.unlimitedHeap());
    }

    private static byte[] encode(CompoundTag tag) throws IOException {
        var output = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, output);
        return output.toByteArray();
    }

    private static final class Pack extends MultiPackResourceManager {
        private final Resource file;
        private byte[] bytes;
        private int opens;

        Pack(ResourceManager resources) throws IOException {
            super(PackType.SERVER_DATA, List.of());
            var source = resources.getResourceOrThrow(FILE);
            try (var input = source.open()) {
                bytes = encode(NbtUtils.addDataVersion(decode(input.readAllBytes()), OLD));
            }
            file =
                    new Resource(
                            source.source(),
                            () -> {
                                opens++;
                                return new ByteArrayInputStream(bytes);
                            });
        }

        @Override
        public Map<Identifier, Resource> listResources(
                String directory, ResourceManager.Selector selector) {
            return Map.of(FILE, file);
        }
    }
}
