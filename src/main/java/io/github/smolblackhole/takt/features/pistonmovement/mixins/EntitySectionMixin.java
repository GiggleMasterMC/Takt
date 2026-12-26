package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.smolblackhole.takt.features.pistonmovement.TntCollisionBox;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntitySection.class)
abstract class EntitySectionMixin {
    @Unique private int takt$primedTnt;
    @Unique private ArrayList<EntityAccess> takt$otherEntities;

    @ModifyExpressionValue(
            method = "add",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/util/ClassInstanceMultiMap;add(Ljava/lang/Object;)Z"))
    private boolean takt$onSectionAdd(boolean added, EntityAccess entity) {
        if (!added) {
            return false;
        }
        if (entity.getClass() == PrimedTnt.class) {
            takt$primedTnt++;
        } else if (takt$otherEntities != null) {
            if (takt$otherEntities.size() + 1 >= takt$primedTnt) {
                takt$otherEntities = null;
            } else {
                takt$otherEntities.add(entity);
            }
        }
        return true;
    }

    @ModifyExpressionValue(
            method = "remove",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/util/ClassInstanceMultiMap;remove(Ljava/lang/Object;)Z"))
    private boolean takt$onSectionRemove(boolean removed, EntityAccess entity) {
        if (!removed) {
            return false;
        }
        if (entity.getClass() == PrimedTnt.class) {
            takt$primedTnt--;
            if (takt$otherEntities != null && takt$otherEntities.size() >= takt$primedTnt) {
                takt$otherEntities = null;
            }
        } else if (takt$otherEntities != null) {
            takt$otherEntities.remove(entity);
            if (takt$otherEntities.isEmpty()) {
                takt$otherEntities = null;
            }
        }
        return true;
    }

    @WrapOperation(
            method =
                    "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/Continuation;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/util/ClassInstanceMultiMap;iterator()Ljava/util/Iterator;"),
            require = 0,
            allow = 1)
    private Iterator<?> takt$collisionCandidates(
            ClassInstanceMultiMap<? extends EntityAccess> storage,
            Operation<Iterator<?>> original,
            @Local(argsOnly = true) AABB box) {
        if (!(box instanceof TntCollisionBox) || takt$primedTnt == 0) {
            return original.call(storage);
        }
        if (takt$otherEntities != null) {
            return takt$otherEntities.iterator();
        }
        int others = storage.size() - takt$primedTnt;
        if (others == 0) {
            return Collections.emptyIterator();
        }
        if (others >= takt$primedTnt) {
            return original.call(storage);
        }

        // Keep section order. PrimedTnt subclasses can override canBeCollidedWith
        var candidates = new ArrayList<EntityAccess>(others);
        for (var entity : storage) {
            if (entity.getClass() != PrimedTnt.class) {
                candidates.add(entity);
            }
        }
        takt$otherEntities = candidates;
        return candidates.iterator();
    }
}
