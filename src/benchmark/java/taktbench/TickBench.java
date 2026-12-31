package taktbench;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sun.management.OperatingSystemMXBean;
import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.CompilationMXBean;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Util;
import net.minecraft.world.scores.ScoreHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Measures a fixed number of native tick samples in a disposable benchmark server */
public final class TickBench implements DedicatedServerModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger(TickBench.class);
    private static final int MAX_TICKS = 100_000;
    private static final int JIT_INTERVAL = 600;
    private static final Action[] ACTIONS =
            new Gson().fromJson(System.getProperty("taktbench.actions", "[]"), Action[].class);
    private static final CompilationMXBean COMPILER = ManagementFactory.getCompilationMXBean();
    private static final ThreadMXBean THREADS =
            ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static final OperatingSystemMXBean SYSTEM =
            ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);

    private static Run run;

    @Override
    public void onInitializeServer() {
        CommandRegistrationCallback.EVENT.register(
                (dispatcher, registries, environment) -> {
                    var command = Commands.literal("taktbench");
                    command.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
                    command.then(sampleCommand("start", false));
                    command.then(sampleCommand("sprint", true));
                    command.then(Commands.literal("replay").executes(context -> Replay.start()));
                    dispatcher.register(command);
                });
    }

    private static LiteralArgumentBuilder<CommandSourceStack> sampleCommand(
            String name, boolean sprint) {
        var ticks = Commands.argument("ticks", IntegerArgumentType.integer(1, MAX_TICKS));
        ticks.executes(
                context -> start(IntegerArgumentType.getInteger(context, "ticks"), sprint, 0));
        if (sprint) {
            var warmup = Commands.argument("warmup", IntegerArgumentType.integer(1, MAX_TICKS));
            warmup.executes(
                    context ->
                            start(
                                    IntegerArgumentType.getInteger(context, "ticks"),
                                    true,
                                    IntegerArgumentType.getInteger(context, "warmup")));
            ticks.then(warmup);
        }
        return Commands.literal(name).then(ticks);
    }

    private static int start(int ticks, boolean sprint, int warmup) {
        if (warmup >= ticks || warmup % JIT_INTERVAL != 0) {
            LOGGER.warn("TAKT_BENCH_FAILED invalid warm-up boundary");
            return 0;
        }
        if (run != null) {
            LOGGER.warn("TAKT_BENCH_FAILED another sample is already running");
            return 0;
        }
        run = new Run(ticks, sprint, warmup);
        return 1;
    }

    public static void recordTick(MinecraftServer server, long tickStart) {
        if (run == null) {
            Replay.tick(server);
            return;
        }
        // Arm at a tick boundary so command parsing and setup stay outside the measured interval
        if (run.start == null) {
            if (run.sprint) {
                // Arm at the end of this tick so all measured ticks belong to the same sprint
                server.tickRateManager().requestGameToSprint(run.durations.length);
            }
            LOGGER.info("TAKT_BENCH_STARTED ticks={}", run.durations.length);
            for (var probe : run.probes) {
                probe.start(run.durations.length);
            }
            run.before = actions(server);
            run.lastCompilation = compilationMillis();
            run.start = Counters.read();
            run.firstTick = server.getTickCount() + 1;
            return;
        }
        if (run.warmup > 0 && server.getTickCount() != run.firstTick + run.count) {
            throw new IllegalStateException("Discontinuous sprint");
        }
        long[] ring = server.getTickTimesNanos();
        run.starts[run.count] = tickStart;
        run.durations[run.count++] = ring[server.getTickCount() % ring.length];
        for (var probe : run.probes) {
            probe.finishTick();
        }
        if (run.count == run.nextSample || run.count == run.durations.length) {
            long now = compilationMillis();
            run.jitMillis[run.samples++] = delta(run.lastCompilation, now);
            run.lastCompilation = now;
            run.nextSample += JIT_INTERVAL;
        }
        if (run.count == run.warmup) {
            for (var probe : run.probes) {
                probe.markWarmup(server);
            }
            run.boundary = Counters.read();
        }
        if (run.count == run.durations.length) {
            Counters end = Counters.read();
            var after = actions(server);
            Run finished = run;
            run = null;
            for (var probe : finished.probes) {
                probe.stop();
            }
            try {
                var totals = new HashMap<String, Long>();
                for (var probe : finished.probes) {
                    probe.write(totals);
                }
                finished.write(end);
                if (ACTIONS.length > 0) {
                    var counts = Map.of("before", finished.before, "after", after);
                    Files.writeString(
                            Path.of("taktbench-actions.json"), new Gson().toJson(counts) + "\n");
                }
                LOGGER.info(
                        "TAKT_BENCH_DONE ticks={} explosions={}",
                        finished.count,
                        totals.getOrDefault("explosions", 0L));
            } catch (IOException failure) {
                LOGGER.error("TAKT_BENCH_FAILED writing results", failure);
            }
        }
    }

    private record Action(String name, String player, String objective) {}

    private static Map<String, Integer> actions(MinecraftServer server) {
        if (ACTIONS.length == 0) return Map.of();
        var board = server.getScoreboard();
        var counts = new HashMap<String, Integer>();
        for (var action : ACTIONS) {
            var objective = board.getObjective(action.objective);
            if (objective == null) {
                throw new IllegalStateException("Missing scoreboard objective " + action.objective);
            }
            var score = board.getPlayerScoreInfo(ScoreHolder.forNameOnly(action.player), objective);
            counts.put(action.name, score == null ? 0 : score.value());
        }
        return counts;
    }

    private static long compilationMillis() {
        return COMPILER != null && COMPILER.isCompilationTimeMonitoringSupported()
                ? COMPILER.getTotalCompilationTime()
                : -1;
    }

    private static final class Run {

        private final long[] durations;
        private final long[] starts;
        private final long[] jitMillis;
        private long lastCompilation;
        private int samples;
        private int nextSample = JIT_INTERVAL;
        private final boolean sprint;
        private final int warmup;
        private Counters boundary;
        private final SampleProbe[] probes =
                ProbeSelection.ACTIVE.samples().stream()
                        .map(GeneratedProbes::sample)
                        .toArray(SampleProbe[]::new);
        private Counters start;
        private Map<String, Integer> before;
        private int firstTick;
        private int count;

        private Run(int ticks, boolean sprint, int warmup) {
            this.warmup = warmup;
            this.sprint = sprint;
            this.durations = new long[ticks];
            this.starts = new long[ticks];
            this.jitMillis = new long[Math.ceilDiv(ticks, JIT_INTERVAL)];
        }

        private void write(Counters end) throws IOException {
            // Write after the final sample so disk I/O and JSON formatting stay outside the run
            if (warmup > 0) {
                writeWindow("taktbench-warmup-", 0, warmup, start, boundary);
            }
            writeWindow("taktbench-", warmup, count, warmup == 0 ? start : boundary, end);
        }

        private void writeWindow(String prefix, int from, int to, Counters begin, Counters end)
                throws IOException {
            try (var writer = Files.newBufferedWriter(Path.of(prefix + "ticks.csv"))) {
                writer.write("tick,nanos,startEpochNanos");
                for (var probe : probes) {
                    writer.write(probe.header());
                }
                writer.write('\n');
                for (int i = from; i < to; i++) {
                    writer.write(Integer.toString(firstTick + i));
                    writer.write(',');
                    writer.write(Long.toString(durations[i]));
                    writer.write(',');
                    writer.write(Long.toString(start.toEpochNanos(starts[i])));
                    for (var probe : probes) {
                        writer.write(probe.columns(i));
                    }
                    writer.write('\n');
                }
            }
            var metrics =
                    new Metrics(
                            to - from,
                            begin.epochMillis,
                            end.epochMillis,
                            end.wallNanos - begin.wallNanos,
                            delta(begin.serverAllocatedBytes, end.serverAllocatedBytes),
                            delta(begin.processAllocatedBytes, end.processAllocatedBytes),
                            delta(begin.processCpuNanos, end.processCpuNanos),
                            delta(begin.serverCpuNanos, end.serverCpuNanos),
                            end.gcCollections - begin.gcCollections,
                            end.gcMillis - begin.gcMillis,
                            begin.heapUsedBytes,
                            end.heapUsedBytes,
                            JIT_INTERVAL,
                            Arrays.copyOfRange(
                                    jitMillis,
                                    from / JIT_INTERVAL,
                                    Math.ceilDiv(to, JIT_INTERVAL)));
            Files.writeString(Path.of(prefix + "metrics.json"), new Gson().toJson(metrics) + "\n");
        }
    }

    private static long delta(long start, long end) {
        return start < 0 || end < 0 ? -1 : end - start;
    }

    private record Counters(
            long epochMillis,
            long wallNanos,
            long tickClockNanos,
            long serverAllocatedBytes,
            long processAllocatedBytes,
            long processCpuNanos,
            long serverCpuNanos,
            long gcCollections,
            long gcMillis,
            long heapUsedBytes) {

        long toEpochNanos(long tickStart) {
            // Both timestamps use the calibration taken at the measurement boundary
            return epochMillis * 1_000_000 + (tickStart - tickClockNanos);
        }

        private static Counters read() {
            long gcCollections = 0;
            long gcMillis = 0;
            for (GarbageCollectorMXBean collector :
                    ManagementFactory.getGarbageCollectorMXBeans()) {
                gcCollections += Math.max(0, collector.getCollectionCount());
                gcMillis += Math.max(0, collector.getCollectionTime());
            }
            return new Counters(
                    System.currentTimeMillis(),
                    System.nanoTime(),
                    Util.getNanos(),
                    THREADS.getCurrentThreadAllocatedBytes(),
                    THREADS.getTotalThreadAllocatedBytes(),
                    SYSTEM.getProcessCpuTime(),
                    THREADS.getCurrentThreadCpuTime(),
                    gcCollections,
                    gcMillis,
                    ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        }
    }

    private record Metrics(
            int ticks,
            long startEpochMillis,
            long endEpochMillis,
            long wallNanos,
            long serverAllocatedBytes,
            long processAllocatedBytes,
            long processCpuNanos,
            long serverCpuNanos,
            long gcCollections,
            long gcMillis,
            long heapUsedBeforeBytes,
            long heapUsedAfterBytes,
            int jitIntervalTicks,
            long[] jitMillis) {}
}
