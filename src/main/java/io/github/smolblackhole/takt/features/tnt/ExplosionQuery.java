package io.github.smolblackhole.takt.features.tnt;

import java.util.ArrayList;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.AABB;

public final class ExplosionQuery extends TntBlastBox {
    static final int MAX_RESERVATION = 16_384;
    private static final int SAMPLE_SIZE = 8;
    private final ArrayList<?> targets;

    public ExplosionQuery(AABB box, ArrayList<?> targets) {
        super(box);
        this.targets = targets;
    }

    boolean hasTargets() {
        return !targets.isEmpty();
    }

    // Partial hits can cluster late in storage. Bound the hint to eight slots per confirmed hit
    boolean reservePartial(int size) {
        int capacity = Math.min(size, MAX_RESERVATION);
        if (targets.size() < Math.ceilDiv(capacity, 8)) return false;
        targets.ensureCapacity(capacity);
        return true;
    }

    public void reserve(int count) {
        if (targets.isEmpty()) {
            targets.ensureCapacity(Math.min(count, MAX_RESERVATION));
        }
    }

    public void sampleTargets(ClassInstanceMultiMap<? extends EntityAccess> storage) {
        int size = storage.size();
        if (size < TntStack.MIN_SIZE || !targets.isEmpty()) {
            return;
        }

        // A blast can visit a packed section and miss the entire stack
        int misses = 0;
        int hits = 0;
        for (var entity : storage) {
            if (entity.getClass() == PrimedTnt.class && contains(((PrimedTnt) entity).position())) {
                if (++hits == SAMPLE_SIZE / 2) {
                    reserve(size);
                    return;
                }
            } else if (++misses > SAMPLE_SIZE / 2) {
                return;
            }
        }
    }
}
