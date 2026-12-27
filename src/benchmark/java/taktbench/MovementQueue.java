package taktbench;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayDeque;

/** Optional server-thread trace of actual ArrayDeque growth, including growth after a clear */
@Probe("movement-queue")
public final class MovementQueue implements SampleProbe {

    private static final VarHandle ELEMENTS = backingArray();
    private static final ThreadLocal<MovementQueue> ACTIVE = new ThreadLocal<>();

    private int[] additions;
    private int[] peaks;
    private int[] growths;
    private int tick;

    @Override
    public void start(int ticks) {
        additions = new int[ticks];
        peaks = new int[ticks];
        growths = new int[ticks];
        ACTIVE.set(this);
    }

    private static VarHandle backingArray() {
        try {
            var lookup = MethodHandles.privateLookupIn(ArrayDeque.class, MethodHandles.lookup());
            return lookup.findVarHandle(ArrayDeque.class, "elements", Object[].class);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot inspect the JDK movement queue", failure);
        }
    }

    public static int capacity(ArrayDeque<?> queue) {
        return ((Object[]) ELEMENTS.get(queue)).length;
    }

    public static void record(int size, boolean grew) {
        var trace = ACTIVE.get();
        if (trace == null) {
            return;
        }
        int tick = trace.tick;
        trace.additions[tick]++;
        trace.peaks[tick] = Math.max(trace.peaks[tick], size);
        if (grew) {
            trace.growths[tick]++;
        }
    }

    @Override
    public void finishTick() {
        tick++;
    }

    @Override
    public void stop() {
        ACTIVE.remove();
    }

    @Override
    public String header() {
        return ",movementAdds,queuePeak,queueGrowths";
    }

    @Override
    public String columns(int index) {
        return "," + additions[index] + "," + peaks[index] + "," + growths[index];
    }
}
