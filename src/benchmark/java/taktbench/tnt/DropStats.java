package taktbench.tnt;

import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import taktbench.Probe;
import taktbench.SampleProbe;

@Probe("explosion-drops")
public final class DropStats implements SampleProbe {
    private static final ThreadMXBean THREADS =
            ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static DropStats current;

    public enum Phase {
        LOOT,
        COLLECT,
        SPAWN
    }

    private long[][] elapsed;
    private long[][] allocated;
    private int tick;
    private int count;
    private boolean collecting;
    private int[] ticks;
    private int[] blocks;
    private int[] stacks;
    private int[] items;
    private long[] order;
    private long[] nanos;
    private long[] bytes;

    @Override
    public void start(int size) {
        // Thirteen explosions per twenty ticks
        elapsed = new long[Phase.values().length][size];
        allocated = new long[Phase.values().length][size];
        ticks = new int[size];
        blocks = new int[size];
        stacks = new int[size];
        items = new int[size];
        order = new long[size];
        nanos = new long[size];
        bytes = new long[size];
        current = this;
    }

    public static void begin(int positions) {
        var run = current;
        if (run == null) return;
        if (run.collecting || run.count == run.ticks.length) {
            throw new IllegalStateException("Unexpected explosion in TNT wave");
        }
        run.collecting = true;
        run.ticks[run.count] = run.tick;
        run.blocks[run.count] = positions;
        run.bytes[run.count] = THREADS.getCurrentThreadAllocatedBytes();
        run.nanos[run.count] = System.nanoTime();
    }

    public static void startPhase(Phase phase) {
        var run = current;
        if (run == null || !run.collecting) return;
        run.allocated[phase.ordinal()][run.count] -= THREADS.getCurrentThreadAllocatedBytes();
        run.elapsed[phase.ordinal()][run.count] -= System.nanoTime();
    }

    public static void finishPhase(Phase phase) {
        var run = current;
        if (run == null || !run.collecting) return;
        run.elapsed[phase.ordinal()][run.count] += System.nanoTime();
        run.allocated[phase.ordinal()][run.count] += THREADS.getCurrentThreadAllocatedBytes();
    }

    public static void spawned(ItemEntity drop) {
        var run = current;
        if (run == null || !run.collecting) return;
        int i = run.count;
        var stack = drop.getItem();
        run.stacks[i]++;
        run.items[i] += stack.getCount();
        long hash = 31 * run.order[i] + Item.getId(stack.getItem());
        hash = 31 * hash + stack.getCount();
        run.order[i] = 31 * hash + drop.blockPosition().asLong();
    }

    public static void end() {
        var run = current;
        if (run == null) return;
        int i = run.count++;
        run.nanos[i] = System.nanoTime() - run.nanos[i];
        run.bytes[i] = THREADS.getCurrentThreadAllocatedBytes() - run.bytes[i];
        run.collecting = false;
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
        if (count != totals.getOrDefault("explosions", -1L)) {
            throw new IOException("Missing explosion block interactions");
        }
        try (var writer = Files.newBufferedWriter(Path.of("taktbench-drops.csv"))) {
            writer.write("index,blocks,stacks,items,order,nanos,bytes");
            writer.write(",lootNs,lootBytes,collectNs,collectBytes,spawnNs,spawnBytes\n");
            var phases = Phase.values();
            for (int i = 0; i < count; i++) {
                writer.write(
                        ticks[i] + "," + blocks[i] + "," + stacks[i] + "," + items[i] + ","
                                + order[i] + "," + nanos[i] + "," + bytes[i]);
                for (var phase : phases) {
                    int key = phase.ordinal();
                    writer.write("," + elapsed[key][i] + "," + allocated[key][i]);
                }
                writer.write('\n');
            }
        }
    }
}
