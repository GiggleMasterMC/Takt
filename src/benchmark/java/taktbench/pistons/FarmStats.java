package taktbench.pistons;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Server-thread counters for the piston farm. Moving a row includes one of its resolutions */
public final class FarmStats {
    private static FarmStats current;

    private int resolutions;
    private int movements;
    private int airNeighbors;
    private long resolveNanos;
    private long moveNanos;

    private FarmStats() {}

    public static void start() {
        if (Boolean.getBoolean("taktbench.pistonFarm")) {
            current = new FarmStats();
        }
    }

    public static void resolved(long nanos) {
        if (current != null) {
            current.resolutions++;
            current.resolveNanos += nanos;
        }
    }

    public static void moved(long nanos) {
        if (current != null) {
            current.movements++;
            current.moveNanos += nanos;
        }
    }

    public static void airNeighbor() {
        if (current != null) {
            current.airNeighbors++;
        }
    }

    public static void finish() throws IOException {
        var sample = current;
        current = null;
        if (sample != null) {
            Files.writeString(Path.of("taktbench-pistons.json"), new Gson().toJson(sample) + "\n");
        }
    }
}
