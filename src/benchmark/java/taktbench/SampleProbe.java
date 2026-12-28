package taktbench;

import java.io.IOException;
import java.util.Map;
import net.minecraft.server.MinecraftServer;

/** One instance per interval, with all hooks detached before writing any results */
public interface SampleProbe {
    void start(int ticks);

    default void finishTick() {}

    default void markWarmup(MinecraftServer server) {}

    void stop();

    default String header() {
        return "";
    }

    default String columns(int tick) {
        return "";
    }

    default void write(Map<String, Long> totals) throws IOException {}
}
