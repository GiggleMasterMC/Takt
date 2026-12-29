package io.github.smolblackhole.takt.features.tnt;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public final class TntExplosion {
    // Fill the default ArrayList capacity before deciding whether the blast is dense
    private static final int INITIAL_HITS = 10;

    public interface DamagePolicy {
        boolean takt$skipChargeDamage();
    }

    public interface DamageHooks {}

    public interface Outcome {
        @Nullable
        List<?> takt$carpetOutcome();
    }

    public interface Hooks {
        void takt$push(Entity target, Vec3 impulse);

        void takt$hit(Entity target, Entity source);
    }

    private final ServerExplosion blast;
    private final ExplosionDamageCalculator calculator;
    private final Entity source;
    private final Vec3 center;
    private final Hooks hooks;
    private final boolean skipDamage;

    public TntExplosion(ServerExplosion blast, ExplosionDamageCalculator calculator, Hooks hooks) {
        this.blast = blast;
        this.calculator = calculator;
        this.source = blast.getDirectSourceEntity();
        this.center = blast.center();
        this.hooks = hooks;
        this.skipDamage = blast instanceof DamagePolicy policy && policy.takt$skipChargeDamage();
    }

    // Consume the iterator returned by the edited list. A callback may move the next target
    public void hurtEntities(Iterator<Entity> targets, List<Entity> candidates) {
        double diameter = blast.radius() * 2.0F;
        var affected = outcomeForDenseBlast(candidates);
        if (affected != null) {
            int count = candidates.size();
            // The query box includes targets outside the blast radius
            for (int i = 0; i < 2 * INITIAL_HITS; i++) {
                if (!targets.hasNext()) return;
                processTarget(targets.next(), diameter);
                if (affected.size() == INITIAL_HITS) {
                    affected.ensureCapacity(Math.min(count, ExplosionQuery.MAX_RESERVATION));
                    break;
                }
            }
        }
        while (targets.hasNext()) {
            processTarget(targets.next(), diameter);
        }
    }

    private @Nullable ArrayList<?> outcomeForDenseBlast(List<Entity> candidates) {
        if (!(hooks instanceof Outcome outcome)
                || candidates.getClass() != ArrayList.class
                || candidates.size() < TntStack.MIN_SIZE) return null;
        var affected = outcome.takt$carpetOutcome();
        if (affected == null || affected.getClass() != ArrayList.class || !affected.isEmpty())
            return null;
        return (ArrayList<?>) affected;
    }

    private void processTarget(Entity target, double diameter) {
        if (target.ignoreExplosion(blast)) return;
        double distance = Math.sqrt(target.distanceToSqr(center)) / diameter;
        if (distance <= 1.0) hit(target, distance);
    }

    private void hit(Entity target, double distance) {
        // Capture the direction before callbacks. Damage may change the position and resistance
        Vec3 point = target instanceof PrimedTnt ? target.position() : target.getEyePosition();
        double x = point.x - center.x;
        double y = point.y - center.y;
        double z = point.z - center.z;
        double length = Math.sqrt(x * x + y * y + z * z);
        boolean charge = target.getClass() == PrimedTnt.class;
        boolean damage = !(skipDamage && charge) && calculator.shouldDamageEntity(blast, target);
        float multiplier = calculator.getKnockbackMultiplier(target);
        float seen = damage || multiplier != 0.0F ? exposure(target) : 0.0F;
        if (damage && source.doTeamsAllowDamage(target)) {
            target.hurtServer(
                    blast.level(),
                    blast.getDamageSource(),
                    calculator.getEntityDamageAmount(blast, target, seen));
        }

        double resistance =
                target instanceof LivingEntity living
                        ? living.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE)
                        : 0.0;
        double force = (1.0 - distance) * seen * multiplier * (1.0 - resistance);
        // Keep Vec3.normalize's threshold and division order, including signed zero
        Vec3 impulse =
                length < 1.0E-5F
                        ? Vec3.ZERO.scale(force)
                        : new Vec3(x / length * force, y / length * force, z / length * force);
        hooks.takt$push(target, impulse);
        if (!charge
                && target.is(EntityTypeTags.REDIRECTABLE_PROJECTILE)
                && target instanceof Projectile projectile) {
            projectile.setOwner(blast.getDamageSource().getEntity());
        } else if (target instanceof Player player
                && !player.isSpectator()
                && (!player.isCreative() || !player.getAbilities().flying)) {
            blast.getHitPlayers().put(player, impulse);
        }
        hooks.takt$hit(target, source);
    }

    private float exposure(Entity target) {
        if (ExplosionSource.isCharge(target)
                && ExplosionVisibility.canSkipRaycast(blast.level(), center, target)) return 1.0F;
        return ServerExplosion.getSeenPercent(center, target);
    }

    // The shuffled positions may include duplicates. A previous callback can replace the next block
    public static void interactWithBlocks(
            ServerExplosion blast,
            Iterator<BlockPos> positions,
            BiConsumer<ItemStack, BlockPos> drops) {
        var level = blast.level();
        while (positions.hasNext()) {
            var pos = positions.next();
            level.getBlockState(pos).onExplosionHit(level, pos, blast, drops);
        }
    }
}
