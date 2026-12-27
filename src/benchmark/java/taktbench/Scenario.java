package taktbench;

import java.util.Map;
import net.minecraft.server.MinecraftServer;

/** One correctness replay. Return true from tick when the observations are complete */
public interface Scenario {
    boolean tick(MinecraftServer server, int tick) throws Exception;

    Map<String, Long> result();
}
