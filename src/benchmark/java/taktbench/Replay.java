package taktbench;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class Replay {
    private static final Logger LOGGER = LoggerFactory.getLogger(Replay.class);
    private static final String NAME = ProbeSelection.ACTIVE.replay();
    private static Scenario active;
    private static int ticks;

    private Replay() {}

    static int start() {
        if (active != null || NAME == null) {
            LOGGER.warn("TAKT_REPLAY_FAILED no replay configured or already running");
            return 0;
        }
        ticks = 0;
        active = GeneratedProbes.replay(NAME);
        return 1;
    }

    static void tick(MinecraftServer server) {
        if (active == null) return;
        try {
            if (++ticks > 1200) throw new IllegalStateException("Replay exceeded 1200 ticks");
            if (!active.tick(server, ticks)) return;
            var result = active.result();
            if (result.isEmpty()) throw new IllegalStateException("No observations");
            Files.writeString(Path.of("taktbench-replay.json"), new Gson().toJson(result));
            LOGGER.info("TAKT_REPLAY_DONE {} ticks={}", NAME, ticks);
        } catch (Exception | AssertionError failure) {
            LOGGER.error("TAKT_REPLAY_FAILED " + NAME, failure);
        }
        active = null;
    }
}
