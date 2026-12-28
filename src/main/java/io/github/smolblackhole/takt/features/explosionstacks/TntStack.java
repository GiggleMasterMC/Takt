package io.github.smolblackhole.takt.features.explosionstacks;

import java.util.ArrayList;
import java.util.Iterator;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.util.Continuation;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.AABB;

public final class TntStack {
    public static final int MIN_SIZE = 128;
    private static final int MAX_OTHER = 16;

    public interface Member {
        void takt$joinStack(TntStack stack);

        void takt$leaveStack();
    }

    private final ArrayList<EntityAccess> others = new ArrayList<>();
    private int stationary;
    private double minX = Double.POSITIVE_INFINITY;
    private double minY = Double.POSITIVE_INFINITY;
    private double minZ = Double.POSITIVE_INFINITY;
    private double maxX = Double.NEGATIVE_INFINITY;
    private double maxY = Double.NEGATIVE_INFINITY;
    private double maxZ = Double.NEGATIVE_INFINITY;
    private double largestMinX = Double.NEGATIVE_INFINITY;
    private double largestMinY = Double.NEGATIVE_INFINITY;
    private double largestMinZ = Double.NEGATIVE_INFINITY;
    private double smallestMaxX = Double.POSITIVE_INFINITY;
    private double smallestMaxY = Double.POSITIVE_INFINITY;
    private double smallestMaxZ = Double.POSITIVE_INFINITY;

    public TntStack(ClassInstanceMultiMap<? extends EntityAccess> storage) {
        for (var entry : storage) {
            if (entry.getClass() != PrimedTnt.class) {
                if (others.size() == MAX_OTHER) {
                    break;
                }
                others.add(entry);
                continue;
            }
            var box = entry.getBoundingBox();
            if (box.getClass() != AABB.class) {
                // Custom boxes can override intersects. Leave this section on the full scan
                break;
            }
            minX = Math.min(minX, box.minX);
            minY = Math.min(minY, box.minY);
            minZ = Math.min(minZ, box.minZ);
            maxX = Math.max(maxX, box.maxX);
            maxY = Math.max(maxY, box.maxY);
            maxZ = Math.max(maxZ, box.maxZ);
            largestMinX = Math.max(largestMinX, box.minX);
            largestMinY = Math.max(largestMinY, box.minY);
            largestMinZ = Math.max(largestMinZ, box.minZ);
            smallestMaxX = Math.min(smallestMaxX, box.maxX);
            smallestMaxY = Math.min(smallestMaxY, box.maxY);
            smallestMaxZ = Math.min(smallestMaxZ, box.maxZ);
            ((Member) entry).takt$joinStack(this);
            stationary++;
        }
    }

    public void detach() {
        stationary--;
    }

    public boolean remove(EntityAccess entity) {
        if (entity.getClass() == PrimedTnt.class) {
            ((Member) entity).takt$leaveStack();
        } else {
            others.remove(entity);
        }
        return stationary != 0;
    }

    public Continuation visit(
            AABB box,
            ClassInstanceMultiMap<EntityAccess> storage,
            AbortableIterationConsumer<EntityAccess> consumer) {
        // A moved or newly added charge keeps the full scan until it leaves the section.
        // Removing a stationary charge can only make the original envelope too large
        if (stationary == 0 || stationary + others.size() != storage.size()) {
            return null;
        }
        if (!box.intersects(minX, minY, minZ, maxX, maxY, maxZ)) {
            return visitOthers(box, storage, consumer);
        }
        if (!hitsEveryCharge(box)) {
            return null;
        }

        var entries = storage.iterator();
        int initial = stationary;
        if (!others.isEmpty() && visitMixedPrefix(box, entries, consumer, initial).shouldAbort()) {
            return Continuation.ABORT;
        }
        return visitCharges(box, entries, consumer, initial);
    }

    // Keep changing hit/miss branches out of the hot loop after the last non-TNT entry
    private Continuation visitMixedPrefix(
            AABB box,
            Iterator<EntityAccess> entries,
            AbortableIterationConsumer<EntityAccess> consumer,
            int initial) {
        var last = others.getLast();
        while (entries.hasNext()) {
            var entry = entries.next();
            boolean knownHit = stationary == initial && entry.getClass() == PrimedTnt.class;
            if ((knownHit || entry.getBoundingBox().intersects(box))
                    && consumer.accept(entry).shouldAbort()) {
                return Continuation.ABORT;
            }
            if (entry == last) {
                break;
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

    // Apply vanilla's six strict overlap tests to the most restrictive face on each axis
    private boolean hitsEveryCharge(AABB box) {
        return box.maxX > largestMinX
                && box.minX < smallestMaxX
                && box.maxY > largestMinY
                && box.minY < smallestMaxY
                && box.maxZ > largestMinZ
                && box.minZ < smallestMaxZ;
    }

    private Continuation visitOthers(
            AABB box,
            ClassInstanceMultiMap<EntityAccess> storage,
            AbortableIterationConsumer<EntityAccess> consumer) {
        int initial = stationary;
        for (var entry : others) {
            if (!entry.getBoundingBox().intersects(box)) {
                continue;
            }
            if (consumer.accept(entry).shouldAbort()) {
                return Continuation.ABORT;
            }
            if (stationary != initial) {
                var remaining = storage.iterator();
                // Resume after the callback without repeating earlier targets
                while (remaining.hasNext() && remaining.next() != entry) {}
                return visitCharges(box, remaining, consumer, initial);
            }
        }
        return Continuation.CONTINUE;
    }
}
