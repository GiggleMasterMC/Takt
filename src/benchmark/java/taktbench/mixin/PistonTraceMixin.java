package taktbench.mixin;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.pistons.PistonScenario;

@ProbeMixin("pistons")
@Mixin(PistonMovingBlockEntity.class)
abstract class PistonTraceMixin {
    @Inject(method = "moveEntityByPiston", at = @At("RETURN"))
    private static void record(
            Direction direction, Entity entity, double amount, Direction axis, CallbackInfo info) {
        PistonScenario.moved(entity);
    }
}
