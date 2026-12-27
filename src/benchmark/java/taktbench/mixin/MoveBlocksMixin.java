package taktbench.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import taktbench.ProbeMixin;
import taktbench.pistons.FarmStats;

@ProbeMixin("piston-movement")
@Mixin(PistonBaseBlock.class)
abstract class MoveBlocksMixin {
    @WrapMethod(method = "checkIfExtend")
    private void measureCheck(Level level, BlockPos pos, BlockState state, Operation<Void> check) {
        long start = System.nanoTime();
        check.call(level, pos, state);
        FarmStats.checked(System.nanoTime() - start);
    }

    @WrapMethod(method = "moveBlocks")
    private boolean measureMovement(
            Level level,
            BlockPos pos,
            Direction facing,
            boolean extending,
            Operation<Boolean> move) {
        long start = System.nanoTime();
        boolean moved = move.call(level, pos, facing, extending);
        FarmStats.moved(System.nanoTime() - start, extending);
        return moved;
    }
}
