package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PistonBaseBlock.class)
abstract class PistonBaseBlockMixin {
    @Inject(
            method = "checkIfExtend",
            at =
                    @At(
                            value = "NEW",
                            target =
                                    "net/minecraft/world/level/block/piston/PistonStructureResolver"),
            cancellable = true,
            require = 1,
            allow = 1)
    private void takt$skipRedundantExtension(
            Level level, BlockPos pos, BlockState state, CallbackInfo ci, @Local Direction facing) {
        if (level.getClass() != ServerLevel.class) {
            return;
        }
        var piston = (PistonBaseBlock) (Object) this;
        if (piston != Blocks.PISTON && piston != Blocks.STICKY_PISTON) {
            return;
        }
        var events = ((PendingEventsAccessor) level).takt$blockEvents();
        // ServerLevel deduplicates events. The queued stroke resolves again in moveBlocks
        if (!events.isEmpty()
                && events.contains(
                        new BlockEventData(
                                pos,
                                piston,
                                PistonBaseBlock.TRIGGER_EXTEND,
                                facing.get3DDataValue()))) {
            ci.cancel();
            return;
        }

        // Neighbor updates can reach the base while its head is still moving
        var front = pos.relative(facing);
        var head = level.getBlockState(front);
        if (head.is(Blocks.MOVING_PISTON)
                && !PistonBaseBlock.isPushable(head, level, front, facing, false, facing)
                && head.getPistonPushReaction() != PushReaction.POPPED) {
            ci.cancel();
        }
    }
}
