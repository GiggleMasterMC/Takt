package taktbench;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayDeque;

/**
 * Optional server-thread trace of actual ArrayDeque growth, including growth
 * after a clear
 */
public final class MovementQueue {

    public static final boolean ENABLED = Boolean.getBoolean("taktbench.movement");
    private static final VarHandle ELEMENTS = ENABLED ? backingArray() : null;
    private static final ThreadLocal<MovementQueue> ACTIVE = new ThreadLocal<>();

    private final int[] additions;
    private final int[] peaks;
    private final int[] growths;
    private int tick;

    private MovementQueue(int ticks) {
        additions = new int[ticks];
        peaks = new int[ticks];
        growths = new int[ticks];
    }

    static MovementQueue start(int ticks) {
        if (!ENABLED) {
            return null;
        }
        var trace = new MovementQueue(ticks);
        ACTIVE.set(trace);
        return trace;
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

    void finishTick() {
        if (++tick == additions.length) {
            ACTIVE.remove();
        }
    }

    String columns(int index) {
        return "," + additions[index] + "," + peaks[index] + "," + growths[index];
    }
}
