package io.github.smolblackhole.takt.integrations.lithium.mixins.pistonmovement;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.smolblackhole.takt.features.pistonmovement.PistonSweep;
import net.caffeinemc.mods.lithium.common.entity.movement.ChunkAwareBlockCollisionSweeper;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ChunkAwareBlockCollisionSweeper.class, remap = false)
abstract class BlockSweeperMixin {
    @Shadow @Final protected Level world;
    @Shadow @Final protected CollisionContext context;
    @Shadow @Final protected AABB box;
    @Shadow @Final protected int minX, minY, minZ, maxX, maxY, maxZ;
    @Shadow protected boolean sectionOversizedBlocks;
    @Shadow protected int cX, cY, cZ, cStartX, cStartZ, cEndX, cEndZ, cTotalSize;

    // Lithium still owns shape checks, traversal order and the deferred last hit.
    @ModifyReturnValue(method = "nextSection", at = @At("TAIL"))
    private boolean takt$trimSweep(boolean found) {
        if (!found || !sectionOversizedBlocks || !(context instanceof EntityCollisionContext ctx))
            return found;
        var bounds =
                PistonSweep.candidates(
                        world,
                        ctx.getEntity(),
                        box,
                        minX - 1,
                        minY - 1,
                        minZ - 1,
                        maxX + 1,
                        maxY + 1,
                        maxZ + 1);
        if (bounds == null) return found;
        int bottom = Math.max(cY, bounds.y0());
        int top = Math.min(cY | 15, bounds.y1());
        if (bottom > top) return found;
        cX = cStartX = bounds.x0();
        cZ = cStartZ = bounds.z0();
        cEndX = bounds.x1();
        cEndZ = bounds.z1();
        cY = bottom;
        cTotalSize = (cEndX - cStartX + 1) * (top - bottom + 1) * (cEndZ - cStartZ + 1);
        return found;
    }
}
