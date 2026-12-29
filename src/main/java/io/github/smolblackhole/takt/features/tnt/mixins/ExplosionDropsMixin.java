package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.DropList;
import io.github.smolblackhole.takt.features.tnt.ExplosionSource;
import io.github.smolblackhole.takt.features.tnt.TntExplosion;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Optimization(
        value = "drops",
        description =
                "Process shuffled blocks against live state and skip full stacks when merging drops")
@Mixin(value = ServerExplosion.class, priority = 400)
abstract class ExplosionDropsMixin {
    @Shadow @Final private ExplosionDamageCalculator damageCalculator;
    @Unique private boolean takt$ordinaryBlocks;

    @Shadow
    private static void addOrAppendStack(List<?> drops, ItemStack stack, BlockPos pos) {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void takt$classifyBlocks(
            CallbackInfo ci, @Local(argsOnly = true) ExplosionDamageCalculator supplied) {
        takt$ordinaryBlocks =
                ExplosionSource.isStandard(
                        (ServerExplosion) (Object) this, supplied, damageCalculator);
    }

    @Unique
    private boolean takt$linkedBlocks() {
        return false;
    }

    @ModifyExpressionValue(
            method = "interactWithBlocks",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Ljava/util/List;iterator()Ljava/util/Iterator;",
                            ordinal = 0),
            require = 0,
            allow = 1)
    private Iterator<BlockPos> takt$processBlocks(
            Iterator<BlockPos> positions, @Local(ordinal = 1) List<?> drops) {
        if (!takt$ordinaryBlocks || !takt$linkedBlocks() || !(drops instanceof DropList))
            return positions;
        TntExplosion.interactWithBlocks(
                (ServerExplosion) (Object) this,
                positions,
                (stack, pos) -> addOrAppendStack(drops, stack, pos));
        return Collections.emptyIterator();
    }

    @ModifyExpressionValue(
            method = "interactWithBlocks",
            at = @At(value = "NEW", target = "()Ljava/util/ArrayList;", remap = false),
            require = 0,
            allow = 1)
    private ArrayList<?> takt$collectDrops(ArrayList<?> original) {
        // Keep collectors supplied or populated by an earlier hook
        return original.getClass() == ArrayList.class && original.isEmpty()
                ? new DropList()
                : original;
    }

    @WrapOperation(
            method = "addOrAppendStack",
            at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private static Iterator<?> takt$mergeCandidates(
            List<?> stacks, Operation<Iterator<?>> original) {
        if (stacks instanceof DropList drops && drops.size() > 1) {
            return drops.candidates();
        }
        return original.call(stacks);
    }
}
