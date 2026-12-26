package io.github.smolblackhole.takt.integrations.carpet.mixins.standalone;

import io.github.smolblackhole.takt.integrations.carpet.CarpetPacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
abstract class PlayerListMixin {
    @Inject(method = "placeNewPlayer", at = @At("HEAD"))
    private void takt$initializeFakePlayerContext(
            Connection connection,
            ServerPlayer player,
            CommonListenerCookie cookie,
            CallbackInfo ci) {
        if (!connection.getClass().getName().equals("carpet.patches.FakeClientConnection")
                || !(connection instanceof PacketContextProvider provider)) {
            return;
        }

        // Carpet skips the login listener that normally sets these Fabric context keys
        CarpetPacketContext.initialize(provider.getPacketContext(), player.level().getServer());
    }
}
