package io.github.smolblackhole.takt.features.explosiontargets;

import io.github.smolblackhole.takt.features.explosionstacks.TntBlastBox;
import java.util.ArrayList;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.AABB;

public final class ExplosionQuery extends TntBlastBox {
    private static final int MIN_SECTION_SIZE = 128;
    private static final int MAX_RESERVATION = 16_384;
    private static final int SAMPLE_SIZE = 8;
    private final ArrayList<?> targets;

    public ExplosionQuery(AABB box, ArrayList<?> targets) {
        super(box);
        this.targets = targets;
    }

    public void reserveTargets(ClassInstanceMultiMap<? extends EntityAccess> storage) {
        int size = storage.size();
        if (size < MIN_SECTION_SIZE || !targets.isEmpty()) {
            return;
        }

        // A blast can visit a packed section and miss the entire stack
        int sampled = 0;
        int hits = 0;
        for (var entity : storage) {
            if (entity.getClass() == PrimedTnt.class && contains(((PrimedTnt) entity).position())) {
                hits++;
            }
            if (++sampled == SAMPLE_SIZE) {
                break;
            }
        }
        if (hits >= SAMPLE_SIZE / 2) {
            targets.ensureCapacity(Math.min(size, MAX_RESERVATION));
        }
    }
}
