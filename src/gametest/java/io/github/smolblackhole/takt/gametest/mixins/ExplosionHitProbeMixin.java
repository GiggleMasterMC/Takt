package io.github.smolblackhole.takt.gametest.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ServerExplosion.class, priority = 900)
abstract class ExplosionHitProbeMixin {
    @Inject(method = "explode", at = @At("HEAD"), cancellable = true)
    private void taktTest$cancelBlast(CallbackInfoReturnable<Integer> result) {
        var source = GameTestPaths.cancelledBlast;
        if (source != null && ((ServerExplosion) (Object) this).getDirectSourceEntity() == source) {
            result.setReturnValue(0);
        }
    }

    @ModifyExpressionValue(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<Entity> taktTest$editTargets(List<Entity> targets) {
        if (GameTestPaths.omittedTarget != null) targets.remove(GameTestPaths.omittedTarget);
        return targets;
    }

    @ModifyExpressionValue(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"))
    private double takt$mirrorRange(double squared, @Local Entity target) {
        return target == GameTestPaths.adjustedRange ? squared * 4 : squared;
    }

    @WrapOperation(
            method = "hurtEntities",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;pushFromExplosion(Lnet/minecraft/world/phys/Vec3;)V"))
    private void takt$mirrorPush(Entity target, Vec3 push, Operation<Void> original) {
        if (target != GameTestPaths.cancelledPush) original.call(target, push);
    }
}
