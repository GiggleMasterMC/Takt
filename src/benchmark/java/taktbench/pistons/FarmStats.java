package taktbench.pistons;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import taktbench.Probe;
import taktbench.SampleProbe;

/** Server-thread counters for the piston farm. Moving a row includes one of its resolutions */
@Probe("piston-movement")
public final class FarmStats implements SampleProbe {
    private static FarmStats current;

    private int resolutions;
    private int movements;
    private int airNeighbors;
    private long resolveNanos;
    private long moveNanos;

    @Override
    public void start(int ticks) {
        current = this;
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

    @Override
    public void stop() {
        current = null;
    }

    @Override
    public void write(Map<String, Long> totals) throws IOException {
        Files.writeString(Path.of("taktbench-pistons.json"), new Gson().toJson(this) + "\n");
    }
}
