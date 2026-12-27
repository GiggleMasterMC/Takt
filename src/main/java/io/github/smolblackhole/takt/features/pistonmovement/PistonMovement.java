package io.github.smolblackhole.takt.features.pistonmovement;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.Vec3;

public final class PistonMovement {
    private PistonMovement() {}

    public static boolean isItemOrTnt(EntityAccess entity) {
        // Both inherit Entity's collision rules. Subclasses can override either side of the check
        var type = entity.getClass();
        return type == PrimedTnt.class || type == ItemEntity.class;
    }

    public static boolean canSkipGroundRead(Entity entity, MoverType mover, Vec3 movement) {
        return mover == MoverType.PISTON
                && entity.getClass() == PrimedTnt.class
                && movement.y == 0
                && !entity.onGround()
                && !entity.horizontalCollision
                && !entity.verticalCollision;
    }
}
