package taktbench;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import taktbench.entities.PathScenario;
import taktbench.entities.TrackingScenario;
import taktbench.pistons.PistonScenario;
import taktbench.players.InventoryScenario;
import taktbench.players.SavePhaseScenario;
import taktbench.terrain.ColdAccessScenario;
import taktbench.terrain.DonjonScenario;
import taktbench.tnt.TntScenario;

final class Replay {
    private static final Logger LOGGER = LoggerFactory.getLogger(Replay.class);
    private static final String NAME = System.getProperty("taktbench.replay", "");
    private static Scenario active;
    private static int ticks;

    private Replay() {}

    static int start() {
        if (active != null || NAME.isEmpty()) {
            LOGGER.warn("TAKT_REPLAY_FAILED no replay configured or already running");
            return 0;
        }
        ticks = 0;
        active =
                switch (NAME) {
                    case "cold-access" -> new ColdAccessScenario();
                    case "donjon" -> new DonjonScenario();
                    case "pistons" -> new PistonScenario();
                    case "path" -> new PathScenario();
                    case "tracking" -> new TrackingScenario();
                    case "inventory" -> new InventoryScenario();
                    case "save-phase" -> new SavePhaseScenario();
                    case "tnt" -> new TntScenario();
                    default -> throw new IllegalArgumentException(NAME);
                };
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
