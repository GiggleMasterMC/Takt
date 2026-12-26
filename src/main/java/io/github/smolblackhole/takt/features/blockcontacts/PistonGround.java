package io.github.smolblackhole.takt.features.blockcontacts;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;

public final class PistonGround {
    private PistonGround() {}

    public static boolean canSkipLookup(Entity entity, MoverType mover, Vec3 movement) {
        return mover == MoverType.PISTON
                && entity.getClass() == PrimedTnt.class
                && movement.y == 0
                && !entity.onGround()
                && !entity.horizontalCollision
                && !entity.verticalCollision;
    }
}
