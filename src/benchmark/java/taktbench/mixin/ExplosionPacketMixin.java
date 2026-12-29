package taktbench.mixin;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import taktbench.ProbeMixin;
import taktbench.tnt.CarpetTntScenario;

@ProbeMixin("tnt-carpet")
@Mixin(ServerLevel.class)
abstract class ExplosionPacketMixin {
    @ModifyArg(
            method = "explode",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private Packet<?> recordPacket(Packet<?> packet) {
        var trace = CarpetTntScenario.active;
        if (trace != null && packet instanceof ClientboundExplodePacket blast)
            trace.packet(blast.blockCount());
        return packet;
    }
}
