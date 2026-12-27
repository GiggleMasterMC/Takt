package io.github.smolblackhole.takt.features.pistonmovement;

import net.minecraft.world.phys.AABB;

// Level forwards the query box unchanged to each section, even across nested lookups
public final class ItemOrTntCollisionBox extends AABB {
    public ItemOrTntCollisionBox(AABB box, double margin) {
        super(
                box.minX - margin,
                box.minY - margin,
                box.minZ - margin,
                box.maxX + margin,
                box.maxY + margin,
                box.maxZ + margin);
    }
}
