package taktbench.mixin;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.players.SavePhaseScenario;
import taktbench.players.SavePhaseScenario.Phase;

@ProbeMixin("save-phase")
@Mixin(PlayerDataStorage.class)
abstract class PlayerDataStorageMixin {
    @Unique
    private static final String CREATE =
            "Ljava/nio/file/Files;createTempFile(Ljava/nio/file/Path;Ljava/lang/String;Ljava/lang/String;[Ljava/nio/file/attribute/FileAttribute;)Ljava/nio/file/Path;";

    @Unique
    private static final String REPLACE =
            "Lnet/minecraft/util/Util;safeReplaceFile(Ljava/nio/file/Path;Ljava/nio/file/Path;Ljava/nio/file/Path;)V";

    @Inject(method = "save", at = @At("HEAD"))
    private void taktbench$start(Player player, CallbackInfo info) {
        SavePhaseScenario.mark(player, Phase.CAPTURE);
    }

    @Inject(method = "save", at = @At(value = "INVOKE", target = CREATE))
    private void taktbench$beforeTemp(Player player, CallbackInfo info) {
        SavePhaseScenario.mark(player, Phase.TEMP);
    }

    @Inject(method = "save", at = @At(value = "INVOKE", target = CREATE, shift = At.Shift.AFTER))
    private void taktbench$afterTemp(Player player, CallbackInfo info) {
        SavePhaseScenario.mark(player, Phase.WRITE);
    }

    @Inject(method = "save", at = @At(value = "INVOKE", target = REPLACE))
    private void taktbench$beforeReplace(Player player, CallbackInfo info) {
        SavePhaseScenario.mark(player, Phase.REPLACE);
    }

    @Inject(method = "save", at = @At(value = "INVOKE", target = REPLACE, shift = At.Shift.AFTER))
    private void taktbench$afterReplace(Player player, CallbackInfo info) {
        SavePhaseScenario.mark(player, Phase.COMPLETE);
    }
}
