package taktbench.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import taktbench.ProbeMixin;
import taktbench.tnt.TntScenario;

@ProbeMixin("tnt")
@Pseudo
@Mixin(targets = "io.github.smolblackhole.takt.features.tnt.TntExplosion", remap = false)
abstract class TntTraceMixin {
    @WrapOperation(
            method = "hit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;hurtServer(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean recordHit(
            Entity entity,
            ServerLevel level,
            DamageSource source,
            float damage,
            Operation<Boolean> original) {
        boolean success = original.call(entity, level, source, damage);
        var trace = TntScenario.active;
        if (trace != null) trace.hit(entity, damage, success);
        return success;
    }

    @WrapOperation(
            method = "hit",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lio/github/smolblackhole/takt/features/tnt/TntExplosion$Hooks;takt$push(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)V"))
    private void recordPush(
            @Coerce Object hooks, Entity entity, Vec3 delta, Operation<Void> original) {
        original.call(hooks, entity, delta);
        var trace = TntScenario.active;
        if (trace != null) trace.push(entity, delta);
    }

    @Inject(method = "hurtEntities", at = @At("HEAD"))
    private void countPass(CallbackInfo ci) {
        if (TntScenario.active != null) System.out.println("TNT replay entered Takt hit loop");
    }

    @Inject(method = "interactWithBlocks", at = @At("HEAD"))
    private static void countBlocks(CallbackInfo ci) {
        if (TntScenario.active != null) System.out.println("TNT replay entered Takt block loop");
    }

    @WrapOperation(
            method = "interactWithBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/block/state/BlockState;onExplosionHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/Explosion;Ljava/util/function/BiConsumer;)V"))
    private static void recordBlock(
            BlockState state,
            ServerLevel level,
            BlockPos pos,
            Explosion explosion,
            BiConsumer<ItemStack, BlockPos> consumer,
            Operation<Void> original) {
        original.call(state, level, pos, explosion, consumer);
        var trace = TntScenario.active;
        if (trace != null) trace.block(pos, state, level.getBlockState(pos));
    }
}
