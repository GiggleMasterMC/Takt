package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.features.structurebounds.TemplateSizeLookup;
import io.github.smolblackhole.takt.features.structurebounds.VerifiedTemplateSizes;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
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
    // The test resource is an empty byte stream
    public static final VerifiedTemplateSizes.Entry ENTRY =
            new VerifiedTemplateSizes.Entry(
                    "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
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
            return new ByteArrayInputStream(new byte[0]);
        }
    }
}
