package io.github.smolblackhole.takt.features.blockcontacts.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.blockcontacts.PistonGround;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
abstract class EntityMixin {
    @WrapOperation(
            method = "move",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 1,
            allow = 1)
    private BlockState takt$groundAfterMove(
            Level level,
            BlockPos pos,
            Operation<BlockState> original,
            @Local(argsOnly = true) MoverType mover,
            @Local(argsOnly = true) Vec3 movement) {
        // Primed TNT emits no movement sounds. Without landing or collision this state is unused
        if (PistonGround.canSkipLookup((Entity) (Object) this, mover, movement)) {
            return Blocks.AIR.defaultBlockState();
        }
        return original.call(level, pos);
    }
}
