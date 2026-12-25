package io.github.smolblackhole.takt.features.autosave.mixins;

import io.github.smolblackhole.takt.features.autosave.PlayerAutosaves.JsonSaveResult;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.stats.ServerStatsCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ServerStatsCounter.class, PlayerAdvancements.class})
abstract class PlayerJsonSaveMixin implements JsonSaveResult {
    @Unique private boolean takt$saveFailed;

    @Inject(method = "save", at = @At("HEAD"))
    private void takt$beginSave(CallbackInfo callback) {
        takt$saveFailed = false;
    }

    // Both writers catch the failure, log it and return normally
    @Inject(
            method = "save",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lorg/slf4j/Logger;error(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"),
            require = 1,
            allow = 1)
    private void takt$recordFailure(CallbackInfo callback) {
        takt$saveFailed = true;
    }

    @Override
    public boolean takt$saveFailed() {
        return takt$saveFailed;
    }
}
