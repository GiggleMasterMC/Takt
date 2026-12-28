package io.github.smolblackhole.takt.features.explosiontargets.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.explosionstacks.TntBlastBox;
import io.github.smolblackhole.takt.features.explosiontargets.ExplosionQuery;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Level.class)
abstract class LevelMixin {
    @ModifyArg(
            method =
                    "getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/entity/LevelEntityGetter;get(Lnet/minecraft/world/phys/AABB;Ljava/util/function/Consumer;)V"),
            index = 0)
    private AABB takt$bindExplosionTargets(
            AABB box,
            @Local(argsOnly = true) Entity source,
            @Local(argsOnly = true) Predicate<? super Entity> filter,
            @Local List<Entity> targets) {
        // PrimedTnt discards itself just before exploding
        if (source != null
                && source.getClass() == PrimedTnt.class
                && source.isRemoved()
                && filter == EntitySelector.NO_SPECTATORS
                && (box.getClass() == AABB.class || box.getClass() == TntBlastBox.class)
                && targets.getClass() == ArrayList.class) {
            return new ExplosionQuery(box, (ArrayList<?>) targets);
        }
        return box;
    }
}
