package io.github.smolblackhole.takt.gametest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelResource;

public final class TemplateFiles implements AutoCloseable {
    private final Path generated;
    private final ArrayList<Path> owned = new ArrayList<>();

    public TemplateFiles(MinecraftServer server) {
        generated = server.getWorldPath(LevelResource.GENERATED_DIR);
    }

    public void write(Identifier id, int version) {
        write(id, version, new StructureTemplate());
    }

    void write(Identifier id, int version, StructureTemplate template) {
        var resource = StructureTemplateManager.WORLD_STRUCTURE_LISTER.idToFile(id);
        var file = generated.resolve(resource.getNamespace()).resolve(resource.getPath());
        var tag = template.save(new CompoundTag());
        tag.putInt("DataVersion", version);
        try {
            Files.createDirectories(file.getParent());
            try (var stream = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
                owned.add(file);
                NbtIo.writeCompressed(tag, stream);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not write " + file, failure);
        }
    }

    @Override
    public void close() {
        for (var file : owned) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException failure) {
                throw new UncheckedIOException("Could not remove " + file, failure);
            }
        }
    }
}
