package io.github.smolblackhole.takt.features.tnt;

import net.minecraft.world.level.entity.EntityAccess;

// Stable section slots. A move or removal leaves a hole, never shifts another group's bits
final class CollisionGroup {
    final CollisionBounds bounds = new CollisionBounds();
    final EntityAccess[] entries = new EntityAccess[Long.SIZE];
    long occupied;

    void add(int slot, EntityAccess entry) {
        entries[slot] = entry;
        occupied |= 1L << slot;
        bounds.include(entry.getBoundingBox());
    }

    void remove(int slot) {
        occupied &= ~(1L << slot);
        entries[slot] = null;
    }
}
