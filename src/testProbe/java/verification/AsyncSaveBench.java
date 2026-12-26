package verification;

import com.sun.management.OperatingSystemMXBean;
import com.sun.management.ThreadMXBean;
import io.github.smolblackhole.takt.features.autosave.PlayerNbtWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.LongStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.Util;

/** Replays captured player NBT at one save per tick against the synchronous Takt writer */
public final class AsyncSaveBench {
    private static final long TICK_NANOS = TimeUnit.MILLISECONDS.toNanos(50);
    private static final int WARMUP_CYCLES = 8;
    private static final int MEASURED_CYCLES = 20;
    private static final int INPUT_LIMIT = 2 * 1024 * 1024;
    private static final int COMPRESSED_LIMIT = 16 * 1024;
    private static final ThreadMXBean THREADS =
            ManagementFactory.getPlatformMXBean(ThreadMXBean.class);

    public static void main(String[] args) throws Exception {
        Path root = Files.createDirectory(Path.of(args[0]));
        var players = new ArrayList<CompoundTag>();
        for (int i = 2; i < args.length; i++) {
            players.add(NbtIo.readCompressed(Path.of(args[i]), NbtAccounter.create(INPUT_LIMIT)));
        }
        if (players.size() < 2) {
            throw new IllegalArgumentException("Expected at least two player snapshots");
        }
        boolean asyncFirst =
                switch (args[1]) {
                    case "AB" -> false;
                    case "BA" -> true;
                    default -> throw new IllegalArgumentException("Run order must be AB or BA");
                };
        run(root, players, asyncFirst);
        run(root, players, !asyncFirst);
        verifyFiles(root, players);
        verifyLateResult(Files.createDirectory(root.resolve("stalled")), players.getFirst());
        System.out.println(
                "Verified matching current and previous NBT; late worker result discarded");
    }

    private static void run(Path root, List<CompoundTag> players, boolean async) throws Exception {
        Path directory = Files.createDirectory(root.resolve(async ? "async" : "sync"));
        var os = ManagementFactory.getPlatformMXBean(OperatingSystemMXBean.class);
        try (var worker = Executors.newSingleThreadExecutor()) {
            measure(directory, players, async, worker, 0, WARMUP_CYCLES);
            long cpuStart = os.getProcessCpuTime();
            long gcStart = collections();
            var measured =
                    measure(directory, players, async, worker, WARMUP_CYCLES, MEASURED_CYCLES);
            long cpu = os.getProcessCpuTime() - cpuStart;
            long gc = collections() - gcStart;
            verifyAccounting(async, measured, MEASURED_CYCLES * players.size());
            report(async, measured, cpu, gc);
        }
    }

    private static Measurement measure(
            Path directory,
            List<CompoundTag> players,
            boolean async,
            ExecutorService worker,
            int firstCycle,
            int cycles)
            throws IOException {
        Pending pending = null;
        int misses = 0;
        int saves = cycles * players.size();
        var ticks = new ArrayList<Tick>(saves + 1);
        var jobs = new ArrayList<Job>(async ? saves : 0);
        var publisher = new Publisher(directory, players);
        long nextTick = System.nanoTime();
        // The extra tick drains the last result using the same path as an ordinary tick
        for (int i = 0; i <= saves; i++) {
            waitUntil(nextTick);
            nextTick += TICK_NANOS;
            long allocated = THREADS.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            Job completed = null;
            if (pending != null) {
                if (pending.output().isDone()) {
                    completed = publisher.settle(pending);
                    if (!pending.expired() && completed == null) {
                        misses++;
                    }
                    pending = null;
                } else if (!pending.expired()) {
                    pending = publisher.expire(pending);
                    misses++;
                }
            }
            if (i < saves) {
                var request = new Save(i % players.size(), firstCycle + i / players.size());
                if (async && pending == null) {
                    // Copy on the owner and move the copy to the worker before advancing the tick
                    var detached = players.get(request.player()).copy();
                    detached.putInt("XpLevel", request.cycle());
                    pending = new Pending(request, submit(worker, detached), false);
                } else {
                    publisher.saveSync(request);
                    if (async) {
                        misses++;
                    }
                }
            }
            long owner = System.nanoTime() - start;
            long bytes = THREADS.getCurrentThreadAllocatedBytes() - allocated;
            if (completed != null) {
                jobs.add(completed);
            }
            ticks.add(new Tick(owner, bytes));
        }
        if (pending != null && !pending.expired()) {
            throw new AssertionError("Live save request left after drain");
        }
        Tick drain = ticks.removeLast();
        return new Measurement(
                List.copyOf(ticks), drain, List.copyOf(jobs), publisher.publications, misses);
    }

    private static Future<Completed> submit(ExecutorService worker, CompoundTag detached) {
        long submitted = System.nanoTime();
        return worker.submit(
                () -> {
                    long allocated = THREADS.getCurrentThreadAllocatedBytes();
                    long start = System.nanoTime();
                    var compressed = new CompressedNbt();
                    NbtIo.writeCompressed(detached, compressed);
                    return new Completed(
                            compressed,
                            new Job(
                                    start - submitted,
                                    System.nanoTime() - start,
                                    THREADS.getCurrentThreadAllocatedBytes() - allocated));
                });
    }

    private static Completed take(Future<Completed> result) {
        if (!result.isDone()) {
            throw new IllegalArgumentException("Save owner cannot wait for compression");
        }
        try {
            return result.get();
        } catch (ExecutionException failed) {
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private static final class Publisher {
        private final Path directory;
        private final List<CompoundTag> players;
        private int publications;

        private Publisher(Path directory, List<CompoundTag> players) {
            this.directory = directory;
            this.players = players;
        }

        private void saveSync(Save request) throws IOException {
            var tag = players.get(request.player());
            tag.putInt("XpLevel", request.cycle());
            publish(request, path -> PlayerNbtWriter.write(tag, path));
        }

        private Pending expire(Pending pending) throws IOException {
            saveSync(pending.request());
            return new Pending(pending.request(), pending.output(), true);
        }

        private Job settle(Pending pending) throws IOException {
            if (pending.expired()) {
                return null;
            }
            Completed completed = take(pending.output());
            if (completed == null) {
                saveSync(pending.request());
                return null;
            }
            publish(pending.request(), completed.bytes()::write);
            return completed.job();
        }

        private void publish(Save request, Write write) throws IOException {
            String name = "player-" + request.player() + ".dat";
            Path temporary = Files.createTempFile(directory, "player-", ".dat");
            boolean published = false;
            try {
                write.to(temporary);
                published =
                        Util.safeReplaceOrMoveFile(
                                directory.resolve(name),
                                temporary,
                                directory.resolve(name + "_old"),
                                false);
                if (!published) {
                    throw new IOException("Failed to publish " + name);
                }
                publications++;
            } finally {
                if (!published) {
                    Files.deleteIfExists(temporary);
                }
            }
        }
    }

    private static void verifyFiles(Path root, List<CompoundTag> players) throws IOException {
        int lastCycle = WARMUP_CYCLES + MEASURED_CYCLES - 1;
        for (int i = 0; i < players.size(); i++) {
            SaveSnapshots.verifyPair(
                    root.resolve("sync"),
                    root.resolve("async"),
                    i,
                    players.get(i),
                    lastCycle,
                    INPUT_LIMIT);
        }
    }

    private static void verifyLateResult(Path directory, CompoundTag fixture) throws Exception {
        var release = new CountDownLatch(1);
        try (var worker = Executors.newSingleThreadExecutor()) {
            try {
                Future<Void> blocker =
                        worker.submit(
                                () -> {
                                    release.await();
                                    return null;
                                });
                var stale = fixture.copy();
                stale.putInt("XpLevel", 1);
                var pending = new Pending(new Save(0, 2), submit(worker, stale), false);
                if (pending.output().isDone()) {
                    throw new AssertionError("Worker must still be stalled");
                }
                var publisher = new Publisher(directory, List.of(fixture));
                var expired = publisher.expire(pending);
                release.countDown();
                blocker.get(5, TimeUnit.SECONDS);
                pending.output().get(5, TimeUnit.SECONDS);
                if (publisher.settle(expired) != null
                        || publisher.publications != 1
                        || Files.exists(directory.resolve("player-0.dat_old"))) {
                    throw new AssertionError("Expected late compression result to be discarded");
                }
                var saved =
                        NbtIo.readCompressed(
                                directory.resolve("player-0.dat"),
                                NbtAccounter.create(INPUT_LIMIT));
                if (!fixture.equals(saved) || saved.getIntOr("XpLevel", -1) != 2) {
                    throw new AssertionError("A late result changed a newer save");
                }
            } finally {
                release.countDown();
            }
        }
    }

    private static void verifyAccounting(boolean async, Measurement measured, int scheduledTicks) {
        int ticks = measured.ticks().size();
        int jobs = measured.jobs().size();
        if (ticks != scheduledTicks
                || measured.publications() != scheduledTicks
                || jobs + measured.misses() != (async ? scheduledTicks : 0)) {
            throw new AssertionError(
                    ("Expected %d scheduled ticks, recorded %d ticks, %d jobs, "
                                    + "%d publications and %d misses")
                            .formatted(
                                    scheduledTicks,
                                    ticks,
                                    jobs,
                                    measured.publications(),
                                    measured.misses()));
        }
    }

    private static void report(boolean async, Measurement measured, long cpu, long gc) {
        var ticks = measured.ticks();
        var jobs = measured.jobs();
        double meanBytes = ticks.stream().mapToLong(Tick::ownerBytes).average().orElseThrow();
        double workerBytes = jobs.stream().mapToLong(Job::allocated).average().orElse(0);
        print("owner_ms", ticks.stream().mapToLong(Tick::ownerNanos));
        print("queue_ms", jobs.stream().mapToLong(Job::queue));
        print("worker_ms", jobs.stream().mapToLong(Job::compression));
        System.out.printf(
                Locale.ROOT,
                "%s scheduled_ticks=%d jobs=%d publications=%d misses=%d drain_ms=%.3f drain_B=%d"
                        + " owner_B/tick=%.0f worker_B/job=%.0f cpu_ms/tick=%.3f collections=%d%n",
                async ? "async" : "sync",
                ticks.size(),
                jobs.size(),
                measured.publications(),
                measured.misses(),
                measured.drain().ownerNanos() / 1e6,
                measured.drain().ownerBytes(),
                meanBytes,
                workerBytes,
                (double) cpu / ticks.size() / 1e6,
                gc);
    }

    private static void print(String field, LongStream values) {
        long[] sorted = values.sorted().toArray();
        if (sorted.length > 0) {
            System.out.printf(
                    Locale.ROOT,
                    "%s p50=%.3f p95=%.3f p99=%.3f%n",
                    field,
                    percentile(sorted, 0.50),
                    percentile(sorted, 0.95),
                    percentile(sorted, 0.99));
        }
    }

    private static double percentile(long[] sorted, double quantile) {
        return sorted[(int) Math.ceil(quantile * sorted.length) - 1] / 1e6;
    }

    private static long collections() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(bean -> bean.getCollectionCount())
                .sum();
    }

    private static void waitUntil(long time) {
        long remaining;
        while ((remaining = time - System.nanoTime()) > 0) {
            LockSupport.parkNanos(remaining);
        }
    }

    private record Save(int player, int cycle) {}

    private record Pending(Save request, Future<Completed> output, boolean expired) {}

    private record Completed(CompressedNbt bytes, Job job) {}

    private record Job(long queue, long compression, long allocated) {}

    private record Tick(long ownerNanos, long ownerBytes) {}

    private record Measurement(
            List<Tick> ticks, Tick drain, List<Job> jobs, int publications, int misses) {}

    @FunctionalInterface
    private interface Write {
        void to(Path file) throws IOException;
    }

    private static final class CompressedNbt extends OutputStream {
        private final ByteBuffer buffer = ByteBuffer.allocate(COMPRESSED_LIMIT);

        @Override
        public void write(int value) throws IOException {
            reserve(1);
            buffer.put((byte) value);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            reserve(length);
            buffer.put(bytes, offset, length);
        }

        private void reserve(int size) throws IOException {
            if (size > buffer.remaining()) {
                throw new IOException("Compressed NBT exceeds benchmark limit");
            }
        }

        private void write(Path file) throws IOException {
            buffer.flip();
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
        }
    }
}
