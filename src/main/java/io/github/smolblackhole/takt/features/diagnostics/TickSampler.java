package io.github.smolblackhole.takt.features.diagnostics;

import com.sun.management.OperatingSystemMXBean;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import net.minecraft.server.MinecraftServer;

/** Tracks one bounded tick window on the server thread */
public final class TickSampler {
    public static final int MAX_TICKS = 12_000;

    private Run run;
    private Report report;

    public boolean start(int ticks) {
        return start(ticks, false);
    }

    public boolean start(int ticks, boolean templates) {
        if (ticks < 1 || ticks > MAX_TICKS) {
            throw new IllegalArgumentException("Invalid Takt sample size: " + ticks);
        }
        if (run != null) {
            return false;
        }
        run = new Run(ticks, templates);
        return true;
    }

    public StopResult stop() {
        if (run == null) {
            return StopResult.NOT_RUNNING;
        }
        if (run.count == 0) {
            cancel();
            return StopResult.CANCELLED;
        }
        run.stopRequested = true;
        return StopResult.FINISHING;
    }

    public void cancel() {
        if (run != null) {
            run.closeTemplates();
            run = null;
        }
    }

    public Progress progress() {
        return run == null ? null : new Progress(run.count, run.samples.length, run.stopRequested);
    }

    public Report report() {
        return report;
    }

    public void completedTick(MinecraftServer server) {
        if (run == null) {
            return;
        }
        // The command can run during a tick, so arm the sample after that tick completes
        if (run.start == null) {
            if (run.measureTemplates) {
                var source = (TemplateLoadSample.Source) server.getStructureTemplateManager();
                run.templates = new TemplateLoadSample(source);
            }
            run.start = Counters.read();
            return;
        }

        long[] ring = server.getTickTimesNanos();
        long nanos = ring[server.getTickCount() % ring.length];
        run.samples[run.count++] = nanos;
        run.sum += nanos;
        if (run.count == run.samples.length || run.stopRequested) {
            run.closeTemplates();
            report = run.summarize(Counters.read());
            run = null;
        }
    }

    public interface Source {
        TickSampler takt$tickSampler();
    }

    public enum StopResult {
        NOT_RUNNING,
        CANCELLED,
        FINISHING
    }

    public record Progress(int recorded, int target, boolean finishing) {}

    public record Report(
            int ticks,
            double meanNanos,
            long p95Nanos,
            long p99Nanos,
            long maxNanos,
            double ticksPerSecond,
            long serverAllocatedBytes,
            long processCpuNanos,
            long gcCollections,
            long gcMillis,
            TemplateLoadSample.Report templates) {}

    private static final class Run {
        private final long[] samples;
        private final boolean measureTemplates;
        private Counters start;
        private TemplateLoadSample templates;
        private int count;
        private double sum;
        private boolean stopRequested;

        private Run(int ticks, boolean measureTemplates) {
            samples = new long[ticks];
            this.measureTemplates = measureTemplates;
        }

        private void closeTemplates() {
            if (templates != null) {
                templates.close();
            }
        }

        private Report summarize(Counters end) {
            // Sort after taking the final counters so reporting cannot inflate the sample
            Arrays.sort(samples, 0, count);
            return new Report(
                    count,
                    sum / count,
                    percentile(95),
                    percentile(99),
                    samples[count - 1],
                    count * 1_000_000_000.0 / Math.max(1, end.wallNanos - start.wallNanos),
                    delta(start.serverAllocatedBytes, end.serverAllocatedBytes),
                    delta(start.processCpuNanos, end.processCpuNanos),
                    delta(start.gcCollections, end.gcCollections),
                    delta(start.gcMillis, end.gcMillis),
                    templates == null ? null : templates.report());
        }

        private long percentile(int percent) {
            int rank = (count * percent + 99) / 100;
            return samples[rank - 1];
        }
    }

    private static long delta(long start, long end) {
        return start < 0 || end < start ? -1 : end - start;
    }

    private record Counters(
            long wallNanos,
            long serverAllocatedBytes,
            long processCpuNanos,
            long gcCollections,
            long gcMillis) {
        private static Counters read() {
            long wallNanos = System.nanoTime();
            long cpuNanos =
                    ManagementFactory.getOperatingSystemMXBean()
                                    instanceof OperatingSystemMXBean system
                            ? system.getProcessCpuTime()
                            : -1;
            long allocated =
                    ManagementFactory.getThreadMXBean() instanceof ThreadMXBean threads
                            ? threads.getCurrentThreadAllocatedBytes()
                            : -1;
            long collections = 0;
            long gcMillis = 0;
            for (var collector : ManagementFactory.getGarbageCollectorMXBeans()) {
                collections = addCounter(collections, collector.getCollectionCount());
                gcMillis = addCounter(gcMillis, collector.getCollectionTime());
            }
            return new Counters(wallNanos, allocated, cpuNanos, collections, gcMillis);
        }

        private static long addCounter(long total, long value) {
            return total < 0 || value < 0 ? -1 : total + value;
        }
    }
}
