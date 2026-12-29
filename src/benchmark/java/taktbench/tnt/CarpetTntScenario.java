package taktbench.tnt;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import taktbench.Probe;
import taktbench.Scenario;

/** Reach Lithium's two air-counting paths through ServerLevel with Carpet in charge of the rays */
@Probe(value = "tnt-carpet", replay = true)
public final class CarpetTntScenario implements Scenario {
    public static CarpetTntScenario active;
    private final Map<String, Long> draws = new LinkedHashMap<>();
    private long calls, blocks, order, packets, packetBlocks;

    @Override
    public boolean tick(MinecraftServer server, int tick) {
        var level = server.overworld();
        var center = new BlockPos(8, level.getMaxY() - 24, 8);
        if (tick == 1) {
            level.setChunkForced(0, 0, true);
            return false;
        }
        if (!level.isPositionEntityTicking(center)) return false;
        var player = server.getPlayerList().getPlayerByName("SavePlain");
        if (player == null || level.players().size() != 1 || player.level() != level) {
            throw new IllegalStateException("Expected one Carpet player in the Overworld");
        }
        var source = new PrimedTnt(EntityTypes.TNT, level);
        source.setPos(Vec3.atCenterOf(center));
        var commands = server.getCommands();
        var console = server.createCommandSourceStack();
        commands.performPrefixedCommand(console, "carpet optimizedTNT true");
        commands.performPrefixedCommand(console, "carpet explosionNoBlockDamage false");
        pair(level, source, player, "normal");
        commands.performPrefixedCommand(console, "carpet tntRandomRange 0.5");
        commands.performPrefixedCommand(console, "carpet mergeTNT true");
        pair(level, source, player, "fixed");
        commands.performPrefixedCommand(console, "carpet explosionNoBlockDamage true");
        pair(level, source, player, "protected");
        return true;
    }

    private void pair(ServerLevel level, PrimedTnt source, ServerPlayer player, String mode) {
        long before = packets;
        player.setPos(source.position().add(96, 0, 0));
        blast(level, source, mode + "Far");
        if (packets != before) throw new IllegalStateException("Unexpected distant packet");
        player.setPos(source.position().add(16, 0, 0));
        blast(level, source, mode + "Near");
        if (packets != before + 1) throw new IllegalStateException("Missing nearby packet");
    }

    private void blast(ServerLevel level, PrimedTnt source, String name) {
        level.getRandom().setSeed(187235);
        active = this;
        try {
            level.explode(
                    source,
                    null,
                    null,
                    source.position(),
                    4,
                    false,
                    Level.ExplosionInteraction.TNT);
            draws.put(name, level.getRandom().nextLong());
        } finally {
            active = null;
        }
    }

    public void collected(List<BlockPos> positions) {
        calls++;
        blocks += positions.size();
        order = 31 * order + positions.size();
        for (var pos : positions) order = 31 * order + pos.asLong();
    }

    public void packet(int count) {
        packets++;
        packetBlocks += count;
    }

    @Override
    public Map<String, Long> result() {
        var result = new LinkedHashMap<>(draws);
        result.put("calls", calls);
        result.put("blocks", blocks);
        result.put("order", order);
        result.put("packets", packets);
        result.put("packetBlocks", packetBlocks);
        return result;
    }
}
