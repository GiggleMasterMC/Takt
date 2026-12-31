package io.github.smolblackhole.takt.features.templateconversion;

import com.mojang.datafixers.DSL;
import com.mojang.datafixers.DataFixer;
import com.mojang.datafixers.schemas.Schema;
import com.mojang.serialization.Dynamic;
import io.github.smolblackhole.takt.features.structurebounds.TemplateSizeLookup;
import io.github.smolblackhole.takt.features.structurebounds.WorldTemplateChecks;
import io.github.smolblackhole.takt.features.templateconversion.TemplateConversions.Budget;
import io.github.smolblackhole.takt.features.templateconversion.mixins.StructureTemplateManagerAccessor;
import io.github.smolblackhole.takt.gametest.StructureBoundsGameTests;
import io.github.smolblackhole.takt.gametest.TemplateFiles;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.storage.LevelResource;

public final class TemplateConversionGameTests {

    private static final Identifier FILE =
            Identifier.withDefaultNamespace("structure/ancient_city/structures/barracks.nbt");
    private static final int OLD = 4325;
    private static final Identifier OTHER =
            Identifier.fromNamespaceAndPath("takt_gametest", "structure/another.nbt");

    @GameTest
    public void usesPackLayoutOnlyForPoolQueries(GameTestHelper test) throws Exception {
        var server = test.getLevel().getServer();
        var file = cacheFile(server);
        var id = OTHER.withPath("another");
        try (var pack = new Pack(server.getResourceManager());
                var cache = new TemplateConversions(file, server.getFixerUpper(), "layout");
                var input = server.getResourceManager().open(FILE)) {
            pack.other = input.readAllBytes();
            await(cache.reload(pack));
            var manager = StructureBoundsGameTests.dedicatedManager(test, pack);
            var source = ((StructureTemplateManagerAccessor) manager).takt$packSource();
            ((TemplateConversions.Source) source).takt$setConversions(cache);
            var lookup = (TemplateSizeLookup) manager;
            var element =
                    StructurePoolElement.single(id.toString())
                            .apply(StructureTemplatePool.Projection.RIGID);
            var reference = StructureBoundsGameTests.dedicatedManager(test, pack);
            var full = reference.get(id).orElseThrow();
            var pos = new BlockPos(-27, 44, 13);
            for (var rotation : Rotation.values()) {
                var a = RandomSource.create(7182);
                var b = RandomSource.create(7182);
                test.assertValueEqual(
                        element.getSize(manager, rotation),
                        element.getSize(reference, rotation),
                        "Size");
                test.assertValueEqual(
                        element.getBoundingBox(manager, pos, rotation),
                        element.getBoundingBox(reference, pos, rotation),
                        "Bounds");
                var expected = element.getShuffledJigsawBlocks(reference, pos, rotation, a);
                test.assertTrue(!expected.isEmpty(), "Fixture has connectors");
                test.assertValueEqual(
                        element.getShuffledJigsawBlocks(manager, pos, rotation, b),
                        expected,
                        "Connector order");
                test.assertValueEqual(b.nextLong(), a.nextLong(), "Next draw");
            }
            var layout = lookup.takt$layout(id);
            test.assertTrue(layout != null, "Queries leave the full repository empty");
            var expected = full.save(new CompoundTag());
            test.assertTrue(
                    layout.save(new CompoundTag()).getListOrEmpty("blocks").size()
                            < expected.getListOrEmpty("blocks").size(),
                    "Layout excludes regular blocks");
            test.assertValueEqual(
                    manager.get(id).orElseThrow().save(new CompoundTag()),
                    expected,
                    "Placement loads the full template");
            test.assertTrue(
                    lookup.takt$layout(id) == null, "Already loaded templates take precedence");
            manager.remove(id);
            test.assertTrue(lookup.takt$layout(id) != null, "Reopen the pack layout");
            try (var files = new TemplateFiles(server)) {
                files.write(id, SharedConstants.getCurrentVersion().dataVersion().version());
                test.assertTrue(
                        WorldTemplateChecks.duringLoad(() -> lookup.takt$layout(id)) == null,
                        "A new world override wins on the next piece load");
                manager.remove(id);
                test.assertTrue(lookup.takt$layout(id) == null, "World overrides take precedence");
            }
            test.assertTrue(lookup.takt$layout(id) != null, "Return to pack after world override");
            pack.other = encode(NbtUtils.addCurrentDataVersion(new CompoundTag()));
            manager.onResourceManagerReload(pack);
            test.assertTrue(
                    lookup.takt$layout(id) == null, "Changed pack bytes invalidate the layout");
        } finally {
            clean(file);
        }
        test.succeed();
    }

    @GameTest
    public void keepsConnectorsFromEveryPalette(GameTestHelper test) throws Exception {
        var source =
                TagParser.parseCompoundFully(
                        """
                {size:[3,1,1],palettes:[
                    [{id:"minecraft:jigsaw"},{id:"minecraft:stone"},{id:"minecraft:air"}],
                    [{id:"minecraft:stone"},{id:"minecraft:jigsaw"},{id:"minecraft:air"}]],
                 blocks:[{pos:[1,0,0],state:1,nbt:{name:"test:b"}},
                         {pos:[2,0,0],state:2},
                         {pos:[0,0,0],state:0,nbt:{name:"test:a"}}]}
                """);
        var layout = decode(TemplateLayout.encode(NbtUtils.addCurrentDataVersion(source)));
        var blocks = source.getListOrEmpty("blocks");
        test.assertValueEqual(
                layout.getListOrEmpty("palettes"),
                source.getListOrEmpty("palettes"),
                "All palettes");
        blocks.remove(1);
        test.assertValueEqual(
                layout.getListOrEmpty("blocks"), blocks, "Connector order and metadata");
        test.succeed();
    }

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
            try (var cache = new TemplateConversions(file, server.getFixerUpper(), "first")) {
                await(cache.reload(pack));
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
            try (var cache = new TemplateConversions(file, server.getFixerUpper(), "first")) {
                test.assertTrue(cache.reload(pack).isDone(), "Warm restart skips worker");
                test.assertValueEqual(pack.opens, 1, "A restart reads only the source fingerprint");
                test.assertValueEqual(
                        decode(resolve(cache, original)), expected, "Persistent conversion");
            }
            pack.opens = 0;
            try (var cache = new TemplateConversions(file, server.getFixerUpper(), "changed")) {
                cache.sampleTick(41, false);
                var rebuilt = cache.reload(pack);
                test.assertTrue(
                        Arrays.equals(resolve(cache, original), original),
                        "A new ruleset rejects stale entries");
                cache.sampleTick(41, true);
                await(rebuilt);
                test.assertValueEqual(pack.opens, 1, "Only the server reads the pack");
                test.assertValueEqual(decode(resolve(cache, original)), expected, "Rebuilt result");
            }
        } finally {
            clean(file);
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
            try (var cache = new TemplateConversions(file, server.getFixerUpper(), "rules")) {
                await(cache.reload(pack));
                converted = resolve(cache, pack.bytes);
            }
            byte[] damaged = Files.readAllBytes(file);
            // Flip a byte in the full template, leaving the ZIP directory intact
            int offset = 30 + (damaged[26] & 255) + (damaged[28] & 255);
            damaged[offset] ^= 1;
            Files.write(file, damaged);
            pack.opens = 0;
            try (var cache = new TemplateConversions(file, server.getFixerUpper(), "rules")) {
                await(cache.reload(pack));
                test.assertValueEqual(pack.opens, 1, "Repair uses the captured bytes");
                test.assertValueEqual(
                        decode(resolve(cache, pack.bytes)), decode(converted), "Repaired NBT");
            }
            int current = SharedConstants.getCurrentVersion().dataVersion().version();
            for (int version : new int[] {current, current + 1}) {
                pack.bytes = encode(NbtUtils.addDataVersion(new CompoundTag(), version));
                try (var cache = new TemplateConversions(file, server.getFixerUpper(), "rules")) {
                    await(cache.reload(pack));
                    test.assertTrue(
                            Arrays.equals(pack.bytes, resolve(cache, pack.bytes)),
                            "Keep bytes for version " + version);
                    test.assertTrue(
                            Arrays.equals(converted, resolve(cache, converted)),
                            "Unlisted input stays untouched");
                }
            }
        } finally {
            clean(file);
        }
        test.succeed();
    }

    @GameTest
    public void adaptsToSmoothedTickTime(GameTestHelper test) {
        test.assertValueEqual(Budget.forTick(24.99f, false), Budget.NORMAL, "Below 25 MSPT");
        test.assertValueEqual(Budget.forTick(25, false), Budget.THROTTLED, "At 25 MSPT");
        test.assertValueEqual(Budget.forTick(40, false), Budget.THROTTLED, "At 40 MSPT");
        test.assertValueEqual(Budget.forTick(40.01f, false), Budget.PAUSED, "Above 40 MSPT");
        test.assertValueEqual(Budget.forTick(80, true), Budget.NORMAL, "Server paused");
        test.succeed();
    }

    @GameTest
    public void ranksEarlierAndRecurringPackLoadsAcrossRestarts(GameTestHelper test)
            throws IOException {
        var file = cacheFile(test.getLevel().getServer());
        try {
            var first = new TemplateHistory(file);
            first.record(OTHER);
            first.record(FILE);
            first.save();
            var second = new TemplateHistory(file);
            test.assertValueEqual(
                    List.copyOf(second.priority()), List.of(OTHER, FILE), "First load wins ties");
            second.record(FILE);
            second.save();
            var third = new TemplateHistory(file);
            third.record(OTHER);
            third.record(FILE);
            third.save();
            var fourth = new TemplateHistory(file);
            test.assertValueEqual(
                    List.copyOf(fourth.priority()),
                    List.of(FILE, OTHER),
                    "Recurring template first");
            fourth.record(OTHER);
            fourth.save();
            test.assertValueEqual(
                    List.copyOf(new TemplateHistory(file).priority()),
                    List.of(OTHER, FILE),
                    "Recent runs carry more weight");
        } finally {
            clean(file);
        }
        test.succeed();
    }

    @GameTest
    public void discardsInFlightConversionOnReloadAndStop(GameTestHelper test) throws IOException {
        var server = test.getLevel().getServer();
        var file = cacheFile(server);
        try (var pack = new Pack(server.getResourceManager())) {
            for (boolean stop : new boolean[] {false, true}) {
                var gate = new BlockingFixer(server.getFixerUpper(), 1);
                var cache = new TemplateConversions(file, gate, "rules");
                var old = cache.reload(pack);
                try {
                    await(gate.entered);
                    var worker = gate.entered.join();
                    test.assertTrue(worker != Thread.currentThread(), "Background conversion");
                    test.assertValueEqual(
                            worker.getPriority(), Thread.MIN_PRIORITY, "Worker priority");
                    test.assertTrue(
                            Arrays.equals(resolve(cache, pack.bytes), pack.bytes),
                            "Normal loader while conversion is blocked");
                    if (stop) {
                        cache.close();
                        gate.resume.complete(null);
                        await(old);
                        test.assertFalse(Files.exists(file), "Stop discards pending ZIP");
                    } else {
                        byte[] previous = pack.bytes;
                        pack.bytes = encode(NbtUtils.addDataVersion(new CompoundTag(), OLD));
                        cache.sampleTick(41, false);
                        var next = cache.reload(pack);
                        gate.resume.complete(null);
                        await(old);
                        test.assertFalse(Files.exists(file), "Reload rejects the previous ZIP");
                        test.assertFalse(next.isDone(), "Pause the new generation under load");
                        cache.sampleTick(24, false);
                        await(next);
                        test.assertTrue(
                                Arrays.equals(resolve(cache, previous), previous),
                                "Previous pack isn't published");
                        test.assertFalse(
                                Arrays.equals(resolve(cache, pack.bytes), pack.bytes),
                                "New pack published after resume");
                    }
                } finally {
                    gate.resume.complete(null);
                    cache.close();
                }
                Files.deleteIfExists(file);
            }
        } finally {
            clean(file);
        }
        test.succeed();
    }

    @GameTest
    public void servesHotConversionsAndReusesValidEntriesWhileBuilding(GameTestHelper test)
            throws IOException {
        var server = test.getLevel().getServer();
        var file = cacheFile(server);
        try (var pack = new Pack(server.getResourceManager())) {
            byte[] expected;
            try (var cache = new TemplateConversions(file, server.getFixerUpper(), "old")) {
                await(cache.reload(pack));
                expected = resolve(cache, pack.bytes);
                resolve(cache, pack.bytes);
                cache.resolve(OTHER, new ByteArrayInputStream(pack.bytes)).close();
            }
            pack.other = encode(NbtUtils.addDataVersion(new CompoundTag(), OLD));
            for (int blockAt : new int[] {2, 1}) {
                var gate = new BlockingFixer(server.getFixerUpper(), blockAt);
                try (var cache = new TemplateConversions(file, gate, "updated")) {
                    var done = cache.reload(pack);
                    try {
                        await(gate.entered);
                        test.assertValueEqual(
                                decode(resolve(cache, pack.bytes)),
                                decode(expected),
                                blockAt == 2
                                        ? "Most frequent ID first after update"
                                        : "Valid ZIP entry");
                        test.assertTrue(
                                Arrays.equals(resolve(cache, pack.other), pack.other),
                                "Pending template stays on the normal loader");
                    } finally {
                        gate.resume.complete(null);
                        await(done);
                    }
                    var modified = new CompoundTag();
                    modified.putInt("test", 1);
                    pack.other = encode(NbtUtils.addDataVersion(modified, OLD));
                }
            }
        } finally {
            clean(file);
        }
        test.succeed();
    }

    private static final class BlockingFixer implements DataFixer {

        final CompletableFuture<Thread> entered = new CompletableFuture<>();
        final CompletableFuture<Void> resume = new CompletableFuture<>();
        final DataFixer delegate;
        int remaining;

        BlockingFixer(DataFixer delegate, int blockAt) {
            this.delegate = delegate;
            this.remaining = blockAt;
        }

        @Override
        public <T> Dynamic<T> update(
                DSL.TypeReference type, Dynamic<T> input, int old, int current) {
            if (--remaining == 0) {
                entered.complete(Thread.currentThread());
                await(resume);
            }
            return delegate.update(type, input, old, current);
        }

        @Override
        public Schema getSchema(int version) {
            return delegate.getSchema(version);
        }
    }

    private static Path cacheFile(MinecraftServer server) throws IOException {
        return Files.createTempDirectory(server.getWorldPath(LevelResource.ROOT), "template-test-")
                .resolve("cache.zip");
    }

    private static void clean(Path file) throws IOException {
        Files.deleteIfExists(file);
        Files.deleteIfExists(file.resolveSibling("cache.zip.hot"));
        // Any leaking temporary snapshot or unfinished archive fails the test
        Files.delete(file.getParent());
    }

    private static void await(CompletableFuture<?> done) {
        done.orTimeout(5, TimeUnit.SECONDS).join();
    }

    private static byte[] resolve(TemplateConversions conversions, byte[] input)
            throws IOException {
        try (var stream = conversions.resolve(FILE, new ByteArrayInputStream(input))) {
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
        private byte[] other;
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
        public ByteArrayInputStream open(Identifier id) throws IOException {
            if (OTHER.equals(id) && other != null) {
                return new ByteArrayInputStream(other);
            }
            throw new IOException("Missing " + id);
        }

        @Override
        public Map<Identifier, Resource> listResources(
                String directory, ResourceManager.Selector selector) {
            var resources = new LinkedHashMap<Identifier, Resource>();
            if (other != null) {
                resources.put(
                        OTHER, new Resource(file.source(), () -> new ByteArrayInputStream(other)));
            }
            resources.put(FILE, file);
            return resources;
        }
    }
}
