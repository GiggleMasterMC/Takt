package taktbench;

import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

@Probe("tnt-waves")
public final class WaveStats implements SampleProbe {
    private static final ThreadMXBean THREADS =
            ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    private static WaveStats active;

    private int index;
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
    public void stop() {
        active = null;
    }

    @Override
    public void write(Map<String, Long> totals) throws IOException {
        try (var writer = Files.newBufferedWriter(Path.of("taktbench-waves.csv"))) {
            writer.write("index,spawned,blasts,tntTargets,tntTraces,");
            writer.write(WINDOWS ? "cycles,tickBytes\n" : "cpuNanos,tickBytes\n");
            for (int i = 0; i < index; i++) {
                if (traces[i] > targets[i] || (blasts[i] > 0 && targets[i] == 0)) {
                    throw new IOException("Missing TNT visibility targets at tick " + i);
                }
                writer.write(
                        i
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
    }
}
