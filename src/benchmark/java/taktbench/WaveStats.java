package taktbench;

import com.google.gson.Gson;
import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.scores.ScoreHolder;

@Probe("tnt-waves")
public final class WaveStats implements SampleProbe {
    private static final ThreadMXBean THREADS =
            ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    private static WaveStats active;

    private int index;
    private int warmup;
    private int waves;
    private int pushed;
    private int[] spawns;
    private int[] blasts;
    private int[] targets;
    private int[] traces;
    private long[] cpu;
    private long[] bytes;
    private long startCpu;
    private long startBytes;

    @Override
    public void start(int ticks) {
        spawns = new int[ticks];
        blasts = new int[ticks];
        targets = new int[ticks];
        traces = new int[ticks];
        cpu = new long[ticks];
        bytes = new long[ticks];
        active = this;
    }

    // Windows reports thread time in steps longer than a blast tick
    private static long threadWork() {
        return WINDOWS ? ThreadCycles.read() : THREADS.getCurrentThreadCpuTime();
    }

    public static void beginTick() {
        if (active == null) return;
        active.startCpu = threadWork();
        active.startBytes = THREADS.getCurrentThreadAllocatedBytes();
    }

    public static void spawn() {
        if (active != null) active.spawns[active.index]++;
    }

    public static void blast() {
        if (active != null) active.blasts[active.index]++;
    }

    public static void target() {
        if (active != null) active.targets[active.index]++;
    }

    public static void trace() {
        if (active != null) active.traces[active.index]++;
    }

    @Override
    public void finishTick() {
        cpu[index] = threadWork() - startCpu;
        bytes[index] = THREADS.getCurrentThreadAllocatedBytes() - startBytes;
        index++;
    }

    @Override
    public void markWarmup(MinecraftServer server) {
        var board = server.getScoreboard();
        var objective = board.getObjective("tbs_tnt");
        waves = board.getPlayerScoreInfo(ScoreHolder.forNameOnly("#waves"), objective).value();
        pushed = board.getPlayerScoreInfo(ScoreHolder.forNameOnly("#pushed"), objective).value();
        warmup = index;
    }

    @Override
    public void stop() {
        active = null;
    }

    @Override
    public void write(Map<String, Long> totals) throws IOException {
        if (warmup > 0) {
            long explosions = writeWindow("taktbench-warmup-waves.csv", 0, warmup);
            var snapshot = Map.of("waves", waves, "pushed", pushed, "explosions", explosions);
            Files.writeString(
                    Path.of("taktbench-boundary.json"), new Gson().toJson(snapshot) + "\n");
        }
        writeWindow("taktbench-waves.csv", warmup, index);
    }

    private long writeWindow(String name, int from, int to) throws IOException {
        long explosions = 0;
        try (var writer = Files.newBufferedWriter(Path.of(name))) {
            writer.write("index,spawned,blasts,tntTargets,tntTraces,");
            writer.write(WINDOWS ? "cycles,tickBytes\n" : "cpuNanos,tickBytes\n");
            for (int i = from; i < to; i++) {
                explosions += blasts[i];
                if (traces[i] > targets[i] || (blasts[i] > 0 && targets[i] == 0)) {
                    throw new IOException("Missing TNT visibility targets at tick " + i);
                }
                writer.write(
                        (i - from)
                                + ","
                                + spawns[i]
                                + ","
                                + blasts[i]
                                + ","
                                + targets[i]
                                + ","
                                + traces[i]
                                + ","
                                + cpu[i]
                                + ","
                                + bytes[i]
                                + "\n");
            }
        }
        return explosions;
    }
}
