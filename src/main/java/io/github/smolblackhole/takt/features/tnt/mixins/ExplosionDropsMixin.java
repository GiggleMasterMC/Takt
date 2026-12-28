package io.github.smolblackhole.takt.features.tnt.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.DropList;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Optimization(
        value = "drops",
        description = "Skip merge attempts against full explosion drop stacks")
@Mixin(ServerExplosion.class)
abstract class ExplosionDropsMixin {
    @Redirect(
            method = "interactWithBlocks",
            at = @At(value = "NEW", target = "()Ljava/util/ArrayList;", remap = false),
            require = 0,
            allow = 1)
    private ArrayList<?> takt$collectDrops() {
        return new DropList();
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
