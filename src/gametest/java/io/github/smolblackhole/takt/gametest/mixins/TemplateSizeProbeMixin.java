package io.github.smolblackhole.takt.gametest.mixins;

import io.github.smolblackhole.takt.features.structurebounds.VerifiedTemplateSizes;
import io.github.smolblackhole.takt.gametest.StructureBoundsGameTests;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VerifiedTemplateSizes.class)
abstract class TemplateSizeProbeMixin {
    @Inject(method = "find", at = @At("HEAD"), cancellable = true)
    private static void taktTest$fixtureSize(
            Identifier id, CallbackInfoReturnable<VerifiedTemplateSizes.Entry> result) {
        if (id.equals(StructureBoundsGameTests.ID)) {
            result.setReturnValue(StructureBoundsGameTests.ENTRY);
        }
    }
}
