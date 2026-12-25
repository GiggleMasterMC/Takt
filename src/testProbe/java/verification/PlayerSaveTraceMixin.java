package verification;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
abstract class PlayerSaveTraceMixin {

    @Inject(method = "save", at = @At("RETURN"))
    private void recordPlayerSave(ServerPlayer player, CallbackInfo info) {
        System.out.printf(
                "AUTOSAVE_TEST_PLAYER tick=%d name=%s xp=%d%n",
                player.level().getServer().getTickCount(),
                player.getScoreboardName(),
                player.experienceLevel);
    }
}
