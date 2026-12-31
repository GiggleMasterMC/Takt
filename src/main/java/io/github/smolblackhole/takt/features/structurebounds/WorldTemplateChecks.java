package io.github.smolblackhole.takt.features.structurebounds;

import java.nio.file.Files;
import java.util.function.Supplier;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.TemplatePathFactory;

/** Check the common world directory once while restoring the pieces of one start */
public final class WorldTemplateChecks {
    private static final ScopedValue<WorldTemplateChecks> CURRENT = ScopedValue.newInstance();

    private Object generation;
    private String namespace;
    private String prefix;
    private boolean missing;

    private WorldTemplateChecks() {}

    public static <T> T duringLoad(Supplier<T> load) {
        return ScopedValue.where(CURRENT, new WorldTemplateChecks()).call(load::get);
    }

    public static boolean restoringPieces() {
        return CURRENT.isBound();
    }

    public static boolean absent(TemplatePathFactory paths, Identifier id, Object generation) {
        if (CURRENT.isBound() && CURRENT.get().directoryMissing(paths, id, generation)) {
            return true;
        }

        var file =
                paths.createAndValidatePathToStructure(
                        id, StructureTemplateManager.WORLD_STRUCTURE_LISTER);
        return Files.notExists(file);
    }

    private boolean directoryMissing(TemplatePathFactory paths, Identifier id, Object current) {
        String path = id.getPath();
        if (generation == current
                && namespace.equals(id.getNamespace())
                && path.startsWith(prefix)) {
            return missing;
        }
        int slash = path.indexOf('/');
        if (slash < 0) {
            return false;
        }

        var directory =
                id.withPath(
                        StructureTemplateManager.WORLD_STRUCTURE_LISTER.prefix()
                                + "/"
                                + path.substring(0, slash));
        boolean absent = Files.notExists(paths.createAndValidatePathToStructure(directory));
        generation = current;
        namespace = id.getNamespace();
        prefix = path.substring(0, slash + 1);
        missing = absent;
        return missing;
    }
}
