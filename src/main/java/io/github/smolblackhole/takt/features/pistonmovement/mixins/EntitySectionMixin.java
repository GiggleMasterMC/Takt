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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntitySection.class)
abstract class EntitySectionMixin {
    @Unique private int takt$nonBlockers;
    @Unique private ArrayList<EntityAccess> takt$potentialBlockers;

    @Unique
    private static boolean takt$cannotBlockTnt(EntityAccess entity) {
        // Both inherit Entity.canBeCollidedWith. Subclasses can override it
        var type = entity.getClass();
        return type == PrimedTnt.class || type == ItemEntity.class;
    }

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
        if (takt$cannotBlockTnt(entity)) {
            takt$nonBlockers++;
        } else if (takt$potentialBlockers != null) {
            if (takt$potentialBlockers.size() + 1 >= takt$nonBlockers) {
                takt$potentialBlockers = null;
            } else {
                takt$potentialBlockers.add(entity);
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
        if (takt$cannotBlockTnt(entity)) {
            takt$nonBlockers--;
            if (takt$potentialBlockers != null
                    && takt$potentialBlockers.size() >= takt$nonBlockers) {
                takt$potentialBlockers = null;
            }
        } else if (takt$potentialBlockers != null) {
            takt$potentialBlockers.remove(entity);
            if (takt$potentialBlockers.isEmpty()) {
                takt$potentialBlockers = null;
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
        if (!(box instanceof TntCollisionBox) || takt$nonBlockers == 0) {
            return original.call(storage);
        }
        if (takt$potentialBlockers != null) {
            return takt$potentialBlockers.iterator();
        }
        int remaining = storage.size() - takt$nonBlockers;
        if (remaining == 0) {
            return Collections.emptyIterator();
        }
        if (remaining >= takt$nonBlockers) {
            return original.call(storage);
        }

        var candidates = new ArrayList<EntityAccess>(remaining);
        for (var entity : storage) {
            if (!takt$cannotBlockTnt(entity)) {
                candidates.add(entity);
            }
        }
        takt$potentialBlockers = candidates;
        return candidates.iterator();
    }
}
