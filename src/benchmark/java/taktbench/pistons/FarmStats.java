package taktbench.pistons;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import taktbench.Probe;
import taktbench.SampleProbe;

/** Server-thread counters for the piston farm. Moving a row includes one of its resolutions */
@Probe("piston-movement")
public final class FarmStats implements SampleProbe {
    private static FarmStats current;

    private int tick;
    private int[] resolutions;
    private int[] blocked;
    private long[] checkNanos;
    private int[] pushes;
    private int[] pulls;
    private int airNeighbors;
    private int pistonListeners;
    private int otherListeners;
    private int pistonTicks;
    private long[] tickOrder;
    private long[] resolveNanos;
    private long[] moveNanos;

    @Override
    public void start(int ticks) {
        resolutions = new int[ticks];
        blocked = new int[ticks];
        checkNanos = new long[ticks];
        pushes = new int[ticks];
        pulls = new int[ticks];
        resolveNanos = new long[ticks];
        moveNanos = new long[ticks];
        tickOrder = new long[ticks];
        current = this;
    }

    public static void checked(long nanos) {
        if (current != null) {
            current.checkNanos[current.tick] += nanos;
        }
    }

    public static void resolved(long nanos, boolean success) {
        if (current != null) {
            current.resolutions[current.tick]++;
            if (!success) {
                current.blocked[current.tick]++;
            }
            current.resolveNanos[current.tick] += nanos;
        }
    }

    public static void moved(long nanos, boolean extending) {
        if (current != null) {
            var strokes = extending ? current.pushes : current.pulls;
            strokes[current.tick]++;
            current.moveNanos[current.tick] += nanos;
        }
    }

    public static void registered(boolean piston) {
        if (current == null) {
            return;
        }
        if (piston) {
            current.pistonListeners++;
        } else {
            current.otherListeners++;
        }
    }

    public static void ticked(long position, boolean extending) {
        if (current != null) {
            current.pistonTicks++;
            int index = current.tick;
            current.tickOrder[index] =
                    31 * Long.rotateLeft(current.tickOrder[index], 17)
                            + (extending ? position : ~position);
        }
    }

    public static void airNeighbor() {
        if (current != null) {
            current.airNeighbors++;
        }
    }

    @Override
    public void finishTick() {
        tick++;
    }

    @Override
    public void stop() {
        current = null;
    }

    @Override
    public void write(Map<String, Long> totals) throws IOException {
        var summary =
                Map.of(
                        "resolutions",
                        Arrays.stream(resolutions).sum(),
                        "movements",
                        Arrays.stream(pushes).sum() + Arrays.stream(pulls).sum(),
                        "airNeighbors",
                        airNeighbors,
                        "pistonListeners",
                        pistonListeners,
                        "otherListeners",
                        otherListeners,
                        "pistonTicks",
                        pistonTicks,
                        "resolveNanos",
                        Arrays.stream(resolveNanos).sum(),
                        "moveNanos",
                        Arrays.stream(moveNanos).sum());
        Files.writeString(Path.of("taktbench-pistons.json"), new Gson().toJson(summary) + "\n");
        try (var writer = Files.newBufferedWriter(Path.of("taktbench-pistons.csv"))) {
            writer.write(
                    "index,pushes,pulls,resolutions,resolveNanos,moveNanos,tickOrder,blocked,checkNanos\n");
            for (int i = 0; i < tick; i++) {
                writer.write(i + "," + pushes[i] + "," + pulls[i] + "," + resolutions[i]);
                writer.write("," + resolveNanos[i] + "," + moveNanos[i] + "," + tickOrder[i]);
                writer.write("," + blocked[i] + "," + checkNanos[i] + "\n");
            }
        }
    }
}
