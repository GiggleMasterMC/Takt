package io.github.smolblackhole.takt.features.structurebounds.mixins;

import io.github.smolblackhole.takt.features.structurebounds.TemplateSizeLookup;
import io.github.smolblackhole.takt.features.structurebounds.VerifiedTemplateSizes;
import io.github.smolblackhole.takt.features.structurebounds.WorldTemplateChecks;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.DirectoryTemplateSource;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.ResourceManagerTemplateSource;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.TemplatePathFactory;
import net.minecraft.world.level.levelgen.structure.templatesystem.loader.TemplateSource;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureTemplateManager.class)
abstract class StructureTemplateManagerMixin implements TemplateSizeLookup {
    @Shadow @Final private Map<Identifier, Optional<StructureTemplate>> structureRepository;
    @Shadow @Final private ResourceManagerTemplateSource resourceManagerSource;
    @Shadow @Final private List<TemplateSource> sources;
    @Shadow @Final private TemplatePathFactory worldTemplates;

    @Unique
    private volatile Map<Identifier, Boolean> takt$verifiedTemplates = new ConcurrentHashMap<>();

    @Unique private volatile Object takt$worldGeneration = new Object();

    @Override
    @Nullable
    public Vec3i takt$verifiedSize(Identifier id) {
        var entry = VerifiedTemplateSizes.find(id);
        if (entry == null
                || structureRepository.containsKey(id)
                || sources.size() != 2
                || sources.getFirst().getClass() != DirectoryTemplateSource.class
                || sources.getLast() != resourceManagerSource
                || resourceManagerSource.getClass() != ResourceManagerTemplateSource.class) {
            return null;
        }

        // Generated templates take precedence and may have different dimensions
        var generation = takt$worldGeneration;
        if (!WorldTemplateChecks.absent(worldTemplates, id, generation)) {
            return null;
        }

        var source = (ResourceManagerTemplateSourceAccessor) resourceManagerSource;
        var verified = takt$verifiedTemplates;
        var resource = source.takt$templateFiles().idToFile(id);
        var resources = source.takt$resources();
        boolean matches =
                verified.computeIfAbsent(id, ignored -> entry.matches(resources, resource));
        // A reload can finish while the old resource stream is still open
        return matches && verified == takt$verifiedTemplates && generation == takt$worldGeneration
                ? entry.size()
                : null;
    }

    @Inject(method = "onResourceManagerReload", at = @At("RETURN"))
    private void takt$forgetVerifiedTemplates(ResourceManager resources, CallbackInfo callback) {
        // Replace the map so an in-flight check cannot populate the new resource generation
        takt$verifiedTemplates = new ConcurrentHashMap<>();
        takt$worldGeneration = new Object();
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void takt$forgetVerifiedTemplate(Identifier id, CallbackInfo callback) {
        takt$worldGeneration = new Object();
        takt$verifiedTemplates.remove(id);
    }

    @Inject(method = "save(Lnet/minecraft/resources/Identifier;)Z", at = @At("RETURN"))
    private void takt$recheckWorldTemplates(
            Identifier id, CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValueZ()) {
            takt$worldGeneration = new Object();
        }
    }
}
