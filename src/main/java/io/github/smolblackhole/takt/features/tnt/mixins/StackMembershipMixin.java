package io.github.smolblackhole.takt.features.tnt.mixins;

import io.github.smolblackhole.takt.config.Optimization;
import io.github.smolblackhole.takt.features.tnt.TntStack;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Optimization("stacks")
@Mixin(PrimedTnt.class)
abstract class StackMembershipMixin implements TntStack.Member {
    @Unique private TntStack takt$stack;
    @Unique private int takt$order;
    @Unique private int takt$velocitySlot;

    @Override
    public Vec3 takt$addVelocity(Vec3 current, double x, double y, double z) {
        var stack = takt$stack;
        if (stack == null) return current.add(x, y, z);

        // Keep Vec3.add hooks. C2 can scalar-replace this sum when only its components escape
        var sum = current.add(x, y, z);
        if (sum.getClass() != Vec3.class || stack != takt$stack) return sum;
        if (takt$velocitySlot < 0) takt$velocitySlot = stack.velocitySlot(sum.x, sum.y, sum.z);
        return stack.velocity(takt$velocitySlot, sum.x, sum.y, sum.z);
    }

    @Override
    public void takt$joinStack(TntStack stack, int order) {
        takt$leaveStack();
        takt$stack = stack;
        takt$order = order;
        takt$velocitySlot = -1;
    }

    @Override
    public int takt$slotIn(TntStack stack) {
        return takt$stack == stack ? takt$order : -1;
    }

    @Override
    public boolean takt$leaveStack() {
        if (takt$stack == null) {
            return false;
        }
        takt$stack.detach(takt$order);
        takt$stack = null;
        return true;
    }

    @Override
    public void takt$moveCharge() {
        if (takt$stack != null) {
            takt$stack.move((PrimedTnt) (Object) this, takt$order);
            takt$stack = null;
        }
    }
}
