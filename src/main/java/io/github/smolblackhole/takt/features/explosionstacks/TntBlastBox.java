package io.github.smolblackhole.takt.features.explosionstacks;

import net.minecraft.world.phys.AABB;

public class TntBlastBox extends AABB {
    public TntBlastBox(double x0, double y0, double z0, double x1, double y1, double z1) {
        super(x0, y0, z0, x1, y1, z1);
    }

    public TntBlastBox(AABB box) {
        this(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }
}
