package io.github.smolblackhole.takt.features.tnt;

import java.util.ArrayList;
import java.util.Iterator;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.util.Continuation;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class TntStack {
    public static final int MIN_SIZE = 128;
    private static final int MAX_INDIVIDUAL = 64;
    private static final int VELOCITY_BITS = 8;

    public interface Member {
        Vec3 takt$addVelocity(Vec3 current, double x, double y, double z);

        void takt$joinStack(TntStack stack, int order);

        int takt$slotIn(TntStack stack);

        boolean takt$leaveStack();

        void takt$moveCharge();
    }

    // Section removal shifts storage indices, but preserves the relative order of surviving entries
    private record Individual(int order, EntityAccess entity) {}

    private final ArrayList<Individual> others = new ArrayList<>();
    private final CollisionBounds bounds = new CollisionBounds();
    private final int originalSize;
    private int stationary;
    private CollisionGroup[] groups;
    private Vec3[] velocities;

    // Charges that start together usually receive the same sequence of impulses
    public int velocitySlot(double x, double y, double z) {
        if (velocities == null) velocities = new Vec3[1 << VELOCITY_BITS];
        long bits =
                Double.doubleToRawLongBits(x)
                        ^ Long.rotateLeft(Double.doubleToRawLongBits(y), 21)
                        ^ Long.rotateLeft(Double.doubleToRawLongBits(z), 42);
        int slot = (int) ((bits * 0x9E3779B97F4A7C15L) >>> (Long.SIZE - VELOCITY_BITS));
        for (int i = 0; i < 4; i++) {
            int candidate = (slot + i) & (velocities.length - 1);
            var previous = velocities[candidate];
            if (previous == null) {
                velocities[candidate] = new Vec3(x, y, z);
                return candidate;
            }
            if (matches(previous, x, y, z)) return candidate;
        }
        return slot;
    }

    // Selection always returns an occupied slot. Hooks can still change velocity between pushes
    public Vec3 velocity(int slot, double x, double y, double z) {
        var previous = velocities[slot];
        if (matches(previous, x, y, z)) return previous;
        return velocities[slot] = new Vec3(x, y, z);
    }

    private static boolean matches(Vec3 previous, double x, double y, double z) {
        return Double.doubleToRawLongBits(previous.x) == Double.doubleToRawLongBits(x)
                && Double.doubleToRawLongBits(previous.y) == Double.doubleToRawLongBits(y)
                && Double.doubleToRawLongBits(previous.z) == Double.doubleToRawLongBits(z);
    }

    public TntStack(ClassInstanceMultiMap<? extends EntityAccess> storage) {
        originalSize = storage.size();
        int order = -1;
        for (var entry : storage) {
            order++;
            if (entry.getClass() != PrimedTnt.class) {
                if (others.size() == MAX_INDIVIDUAL) {
                    break;
                }
                others.add(new Individual(order, entry));
                continue;
            }
            var box = entry.getBoundingBox();
            if (box.getClass() != AABB.class || box.hasNaN()) {
                // Custom boxes can override intersects. A NaN would invalidate the entire envelope
                break;
            }
            bounds.include(box);
            ((Member) entry).takt$joinStack(this, order);
            stationary++;
        }
    }

    public void detach(int order) {
        stationary--;
        if (groups != null) {
            groups[order / Long.SIZE].remove(order % Long.SIZE);
        }
    }

    public void append(EntityAccess entity) {
        if (others.size() < MAX_INDIVIDUAL) {
            others.add(new Individual(Integer.MAX_VALUE, entity));
        }
    }

    public void move(PrimedTnt charge, int order) {
        detach(order);
        if (others.size() == MAX_INDIVIDUAL) {
            return;
        }
        int index = others.size();
        while (index > 0 && others.get(index - 1).order() > order) {
            index--;
        }
        others.add(index, new Individual(order, charge));
    }

    public boolean remove(EntityAccess entity) {
        if (entity.getClass() == PrimedTnt.class && ((Member) entity).takt$leaveStack()) {
            return stationary != 0;
        }
        for (int i = 0; i < others.size(); i++) {
            if (others.get(i).entity() == entity) {
                others.remove(i);
                break;
            }
        }
        return stationary != 0;
    }

    public Continuation visit(
            AABB box,
            ClassInstanceMultiMap<EntityAccess> storage,
            AbortableIterationConsumer<EntityAccess> consumer) {
        // Overflow and unsupported boxes leave entries unaccounted for. Shrinking the stationary
        // set can only make the original full-hit and miss tests more conservative
        int size = storage.size();
        if (stationary == 0 || stationary + others.size() != size) {
            return null;
        }
        if (bounds.missesAll(box)) {
            return visitIndividuals(0, box, storage, consumer);
        }
        if (!bounds.coversAll(box)) {
            return visitGroups(box, storage, consumer);
        }
        if (box instanceof ExplosionQuery query) {
            // Even one extra hit can force a copy. Spare slots are bounded by MAX_INDIVIDUAL
            query.reserve(size);
        }

        var entries = storage.iterator();
        int initial = stationary;
        if (!others.isEmpty() && visitMixedPrefix(box, entries, consumer, initial).shouldAbort()) {
            return Continuation.ABORT;
        }
        return visitCharges(box, entries, consumer, initial);
    }

    // Keep individual box checks out of the hot loop after the last exception
    private Continuation visitMixedPrefix(
            AABB box,
            Iterator<EntityAccess> entries,
            AbortableIterationConsumer<EntityAccess> consumer,
            int initial) {
        int index = 0;
        var next = others.getFirst().entity();
        while (stationary == initial && entries.hasNext()) {
            var entry = entries.next();
            if ((entry != next || entry.getBoundingBox().intersects(box))
                    && consumer.accept(entry).shouldAbort()) {
                return Continuation.ABORT;
            }
            if (entry == next) {
                if (++index == others.size()) {
                    break;
                }
                next = others.get(index).entity();
            }
        }
        return Continuation.CONTINUE;
    }

    private Continuation visitCharges(
            AABB box,
            Iterator<EntityAccess> entries,
            AbortableIterationConsumer<EntityAccess> consumer,
            int initial) {
        while (entries.hasNext()) {
            var entry = entries.next();
            // After a callback moves a charge, test every remaining entry individually
            if (stationary != initial && !entry.getBoundingBox().intersects(box)) {
                continue;
            }
            if (consumer.accept(entry).shouldAbort()) {
                return Continuation.ABORT;
            }
        }
        return Continuation.CONTINUE;
    }

    // Only partial queries need a second level. The whole-stack paths never allocate it
    private CollisionGroup[] indexGroups(ClassInstanceMultiMap<EntityAccess> storage) {
        var index = new CollisionGroup[Math.ceilDiv(originalSize, Long.SIZE)];
        for (var entry : storage) {
            if (!(entry instanceof Member member)) continue;
            int order = member.takt$slotIn(this);
            if (order < 0) continue;
            int group = order / Long.SIZE;
            if (index[group] == null) index[group] = new CollisionGroup();
            index[group].add(order % Long.SIZE, entry);
        }
        return index;
    }

    private Continuation visitGroups(
            AABB box,
            ClassInstanceMultiMap<EntityAccess> storage,
            AbortableIterationConsumer<EntityAccess> consumer) {
        if (groups == null) groups = indexGroups(storage);
        var sample = box instanceof ExplosionQuery query && !query.hasTargets() ? query : null;
        int initial = stationary;
        int other = 0;
        for (int i = 0; i < groups.length; i++) {
            var group = groups[i];
            if (group == null || group.occupied == 0 || group.bounds.missesAll(box)) continue;
            boolean full = group.bounds.coversAll(box);
            long slots = group.occupied;
            while (slots != 0) {
                int slot = Long.numberOfTrailingZeros(slots);
                // Merge live exceptions with stationary slots in Minecraft's iteration order
                boolean individual =
                        other < others.size() && others.get(other).order() < i * Long.SIZE + slot;
                EntityAccess entry;
                if (individual) {
                    entry = others.get(other++).entity();
                } else {
                    entry = group.entries[slot];
                    slots &= slots - 1;
                }
                if (((!individual && full) || entry.getBoundingBox().intersects(box))
                        && consumer.accept(entry).shouldAbort()) {
                    return Continuation.ABORT;
                }
                if (stationary != initial) {
                    return resumeAfter(entry, box, storage, consumer, initial);
                }
            }
            if (sample != null && sample.reservePartial(storage.size())) sample = null;
        }
        return visitIndividuals(other, box, storage, consumer);
    }

    private Continuation visitIndividuals(
            int start,
            AABB box,
            ClassInstanceMultiMap<EntityAccess> storage,
            AbortableIterationConsumer<EntityAccess> consumer) {
        int initial = stationary;
        for (int i = start; i < others.size(); i++) {
            var entry = others.get(i).entity();
            if (entry.getBoundingBox().intersects(box) && consumer.accept(entry).shouldAbort()) {
                return Continuation.ABORT;
            }
            if (stationary != initial) return resumeAfter(entry, box, storage, consumer, initial);
        }
        return Continuation.CONTINUE;
    }

    private Continuation resumeAfter(
            EntityAccess entry,
            AABB box,
            ClassInstanceMultiMap<EntityAccess> storage,
            AbortableIterationConsumer<EntityAccess> consumer,
            int initial) {
        var remaining = storage.iterator();
        // A callback can move a previously rejected charge into the unvisited suffix
        while (remaining.hasNext() && remaining.next() != entry) {}
        return visitCharges(box, remaining, consumer, initial);
    }
}
