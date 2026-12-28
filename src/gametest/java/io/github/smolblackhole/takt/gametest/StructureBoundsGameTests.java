package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.structurebounds.TemplateSizeLookup;
import io.github.smolblackhole.takt.features.structurebounds.VerifiedTemplateSizes;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.SharedConstants;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.ResourceManagerTemplateSource;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;

public final class StructureBoundsGameTests {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("takt_gametest", "bounds");
    // The two known resources contain zero bytes and a single 0x01 byte
    public static final VerifiedTemplateSizes.Entry ENTRY =
            new VerifiedTemplateSizes.Entry(
                    Set.of(
                            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                            "4bf5122f344554c53bde2ebb8cd2b7e3d1600ad631c385a5d7cce23c7785459a"),
                    new Vec3i(3, 5, 7));

    @GameTest
    public void rechecksTemplateAfterOverrideRemovalAndReload(GameTestHelper test)
            throws ReflectiveOperationException {
        var server = test.getLevel().getServer();
        var storage = MinecraftServer.class.getDeclaredField("storageSource");
        storage.setAccessible(true);
        try (var pack = new TemplatePack();
                var replacement = new TemplatePack()) {
            var manager =
                    new StructureTemplateManager(
                            pack,
                            (LevelStorageAccess) storage.get(server),
                            server.getFixerUpper(),
                            server.registryAccess().lookupOrThrow(Registries.BLOCK));
            var lookup = (TemplateSizeLookup) manager;
            var sources = StructureTemplateManager.class.getDeclaredField("sources");
            sources.setAccessible(true);
            var all = (List<?>) sources.get(manager);
            test.assertTrue(
                    lookup.takt$verifiedSize(ID) == null,
                    "Extra GameTest sources require the full loader");
            // Only the isolated manager gets the two sources present on a dedicated server
            var resources =
                    all.stream()
                            .filter(ResourceManagerTemplateSource.class::isInstance)
                            .findFirst()
                            .orElseThrow();
            sources.set(manager, List.of(all.getFirst(), resources));
            test.assertTrue(
                    ENTRY.size().equals(lookup.takt$verifiedSize(ID)), "Use the known resource");
            pack.bytes = new byte[] {1};
            manager.onResourceManagerReload(pack);
            test.assertTrue(
                    ENTRY.size().equals(lookup.takt$verifiedSize(ID)),
                    "Accept the second resource");
            test.assertValueEqual(pack.reads, 2, "Read each resource once across both hashes");
            pack.bytes = new byte[] {2};
            manager.onResourceManagerReload(pack);
            test.assertTrue(
                    lookup.takt$verifiedSize(ID) == null, "Unknown bytes require the full loader");
            pack.bytes = new byte[0];
            manager.onResourceManagerReload(pack);
            test.assertTrue(
                    ENTRY.size().equals(lookup.takt$verifiedSize(ID)),
                    "Restore the original resource");
            try (var files = new TemplateFiles(server)) {
                files.write(ID, SharedConstants.getCurrentVersion().dataVersion().version());
                test.assertTrue(
                        lookup.takt$verifiedSize(ID) == null,
                        "World template wins over verified size");
            }
            manager.remove(ID);
            pack.fail = true;
            test.assertTrue(lookup.takt$verifiedSize(ID) == null, "Failed read falls back");
            pack.fail = false;
            manager.remove(ID);
            pack.duringRead = () -> manager.onResourceManagerReload(replacement);
            replacement.fail = true;
            test.assertTrue(
                    lookup.takt$verifiedSize(ID) == null,
                    "Discard the previous pack's in-flight result");
            test.assertTrue(lookup.takt$verifiedSize(ID) == null, "Recheck the replacement pack");
            test.assertValueEqual(replacement.reads, 1, "The new generation owns its own result");
        }
        test.succeed();
    }

    private static final class TemplatePack extends MultiPackResourceManager {
        private byte[] bytes = new byte[0];
        private int reads;
        private boolean fail;
        private Runnable duringRead;

        TemplatePack() {
            super(PackType.SERVER_DATA, List.of());
        }

        @Override
        public InputStream open(Identifier file) throws IOException {
            reads++;
            if (fail) {
                throw new IOException("Test template unavailable");
            }
            if (duringRead != null) {
                duringRead.run();
            }
            return new ByteArrayInputStream(bytes);
        }
    }
}
