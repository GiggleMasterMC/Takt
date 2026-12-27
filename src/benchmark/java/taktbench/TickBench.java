package taktbench;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.sun.management.OperatingSystemMXBean;
import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import taktbench.pistons.FarmStats;

/** Measures a fixed number of native tick samples in a disposable benchmark server */
public final class TickBench implements DedicatedServerModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger(TickBench.class);
    private static final int MAX_TICKS = 100_000;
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
        ticks.executes(context -> start(IntegerArgumentType.getInteger(context, "ticks"), sprint));
        return Commands.literal(name).then(ticks);
    }

    private static int start(int ticks, boolean sprint) {
        if (run != null) {
            LOGGER.warn("TAKT_BENCH_FAILED another sample is already running");
            return 0;
        }
        run = new Run(ticks, sprint);
        return 1;
    }

    public static void seedBlast(ServerLevel level) {
        if (run != null && run.start != null) {
            // Repeat the same ray lengths for each wave, independent of world RNG during startup
            level.getRandom().setSeed(187234L + ++run.blastsThisTick);
            run.explosions++;
        }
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
            run.movement = MovementQueue.start(run.durations.length);
            FarmStats.start();
            run.start = Counters.read();
            run.firstTick = server.getTickCount() + 1;
            return;
        }
        long[] ring = server.getTickTimesNanos();
        run.starts[run.count] = tickStart;
        run.durations[run.count++] = ring[server.getTickCount() % ring.length];
        run.blastsThisTick = 0;
        if (run.movement != null) {
            run.movement.finishTick();
        }
        if (run.count == run.durations.length) {
            Counters end = Counters.read();
            Run finished = run;
            run = null;
            try {
                FarmStats.finish();
                finished.write(end);
                LOGGER.info(
                        "TAKT_BENCH_DONE ticks={} explosions={}",
                        finished.count,
                        finished.explosions);
            } catch (IOException failure) {
                LOGGER.error("TAKT_BENCH_FAILED writing results", failure);
            }
        }
    }

    private static final class Run {

        private final long[] durations;
        private final long[] starts;
        private final boolean sprint;
        private MovementQueue movement;
        private Counters start;
        private int firstTick;
        private int blastsThisTick;
        private int explosions;
        private int count;

        private Run(int ticks, boolean sprint) {
            this.sprint = sprint;
            this.durations = new long[ticks];
            this.starts = new long[ticks];
        }

        private void write(Counters end) throws IOException {
            // Write after the final sample so disk I/O and JSON formatting stay outside the run
            try (var writer = Files.newBufferedWriter(Path.of("taktbench-ticks.csv"))) {
                writer.write("tick,nanos,startEpochNanos");
                if (movement != null) {
                    writer.write(",movementAdds,queuePeak,queueGrowths");
                }
                writer.write('\n');
                for (int i = 0; i < durations.length; i++) {
                    writer.write(Integer.toString(firstTick + i));
                    writer.write(',');
                    writer.write(Long.toString(durations[i]));
                    writer.write(',');
                    writer.write(Long.toString(start.toEpochNanos(starts[i])));
                    if (movement != null) {
                        writer.write(movement.columns(i));
                    }
                    writer.write('\n');
                }
            }
            var metrics =
                    new Metrics(
                            count,
                            start.epochMillis,
                            end.epochMillis,
                            end.wallNanos - start.wallNanos,
                            delta(start.serverAllocatedBytes, end.serverAllocatedBytes),
                            delta(start.processAllocatedBytes, end.processAllocatedBytes),
                            delta(start.processCpuNanos, end.processCpuNanos),
                            delta(start.serverCpuNanos, end.serverCpuNanos),
                            end.gcCollections - start.gcCollections,
                            end.gcMillis - start.gcMillis,
                            start.heapUsedBytes,
                            end.heapUsedBytes);
            Files.writeString(Path.of("taktbench-metrics.json"), new Gson().toJson(metrics) + "\n");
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
            long heapUsedAfterBytes) {}
}
