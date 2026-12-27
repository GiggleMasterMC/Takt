package io.github.smolblackhole.takt.integrations.lithium.mixins.pistonmovement;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import io.github.smolblackhole.takt.features.pistonmovement.PistonMovement;
import java.util.ArrayList;
import java.util.List;
import net.caffeinemc.mods.lithium.common.entity.LithiumEntityCollisions;
import net.caffeinemc.mods.lithium.common.entity.movement.ChunkAwareBlockCollisionSweeperVoxelShape;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Entity.class, priority = 1100)
abstract class PistonCollisionMixin {
    @Inject(
            method = "lithium$CollideMovement",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "net/caffeinemc/mods/lithium/common/util/collections/LazyList"),
            cancellable = true,
            require = 0,
            allow = 1,
            remap = false)
    private static void takt$collideOnce(
            Entity entity,
            Vec3 movement,
            AABB box,
            Level level,
            List<VoxelShape> entities,
            LocalBooleanRef pending,
            CallbackInfoReturnable<Vec3> result,
            @Local(ordinal = 1) AABB query,
            @Local ChunkAwareBlockCollisionSweeperVoxelShape blocks) {
        if (entity == null
                || !PistonMovement.isItemOrTnt(entity)
                || movement.y != 0
                || (movement.x == 0) == (movement.z == 0)
                || pending == null
                || !pending.get()
                || entity.maxUpStep() != 0
                || !(entities instanceof ArrayList<VoxelShape> shapes)
                || !shapes.isEmpty()) {
            return;
        }

        // A single axis consumes the sweeper once. No step-up can reuse the deferred entity list
        var axis = movement.x != 0 ? Direction.Axis.X : Direction.Axis.Z;
        double distance = Shapes.collide(axis, box, () -> blocks, movement.get(axis));
        if (distance != 0) {
            LithiumEntityCollisions.appendEntityCollisions(shapes, level, entity, query);
            LithiumEntityCollisions.appendWorldBorderCollision(shapes, entity, query);
            LithiumEntityCollisions.addLastBlockCollisionIfRequired(true, blocks, shapes);
            if (!shapes.isEmpty()) {
                distance = Shapes.collide(axis, box, shapes, distance);
            }
            pending.set(false);
        }
        result.setReturnValue(movement.with(axis, distance));
    }
}
