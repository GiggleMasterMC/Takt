package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;

public final class ExplosionDamageTests {
    @GameTest
    public void recheckTeamsBetweenTntHits(GameTestHelper test) {
        var scoreboard = test.getLevel().getScoreboard();
        try (var fixture = ExplosionFixture.inAir(test)) {
            var source = fixture.charge(0, 0, 0);
            var first = fixture.spawn(fixture.charge(1, 0, 0));
            var second = fixture.spawn(fixture.charge(2, 0, 0));
            var team = scoreboard.addPlayerTeam(source.getScoreboardName());
            try {
                team.setAllowFriendlyFire(false);
                scoreboard.addPlayerToTeam(first.getScoreboardName(), team);
                scoreboard.addPlayerToTeam(second.getScoreboardName(), team);
                var hits = new ArrayList<Entity>();
                var calculator =
                        new ExplosionDamageCalculator() {
                            @Override
                            public float getEntityDamageAmount(
                                    Explosion blast, Entity target, float exposure) {
                                hits.add(target);
                                if (target == first) {
                                    scoreboard.addPlayerToTeam(source.getScoreboardName(), team);
                                }
                                return super.getEntityDamageAmount(blast, target, exposure);
                            }
                        };
                new ServerExplosion(
                                test.getLevel(),
                                source,
                                null,
                                calculator,
                                source.position(),
                                4,
                                false,
                                Explosion.BlockInteraction.KEEP)
                        .explode();
                test.assertValueEqual(hits, List.of(first), "Team change protects the second TNT");
                test.assertValueEqual(
                        second.getDeltaMovement(), new Vec3(0.75, 0, 0), "Allied TNT still moves");
                team.setAllowFriendlyFire(true);
                test.assertTrue(source.doTeamsAllowDamage(second), "Friendly fire allows the hit");
            } finally {
                scoreboard.removePlayerTeam(team);
            }
        }
        test.succeed();
    }

    @GameTest
    public void preserveDenseExplosionTargetOrder(GameTestHelper test) {
        var level = test.getLevel();
        try (var fixture = ExplosionFixture.atSectionBoundary(test)) {
            var source = fixture.spawn(fixture.charge(0, 0, 0));
            var box = source.getBoundingBox().inflate(3);
            source.discard();
            for (int i = 0; i < 128; i++) {
                fixture.spawn(fixture.charge(-1, 0, 0));
            }
            var outside = fixture.spawn(fixture.charge(-6, 0, 0));
            var edge = fixture.spawn(fixture.charge(-3.75, 0, 0));
            var golem = new IronGolem(EntityTypes.IRON_GOLEM, level);
            golem.setPos(source.position().add(1, 0, 0));
            fixture.spawn(golem);

            var expected = level.getEntities((Entity) null, box);
            var targets = level.getEntities(source, box);
            test.assertTrue(targets.contains(edge), "A box can overlap with its center outside");
            test.assertTrue(targets.contains(golem), "Include mixed targets across the boundary");
            test.assertFalse(targets.contains(outside), "Skip misses in a dense section");
            test.assertValueEqual(targets, expected, "Preserve target order across sections");
        }
        test.succeed();
    }

    @GameTest
    public void preservesCustomTntDamageAndKnockback(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var source = fixture.charge(0, 0, 0);
            var target = fixture.spawn(fixture.charge(2, 0, 0));
            var calculator = new HalfKnockback();
            var blast =
                    new ServerExplosion(
                            test.getLevel(),
                            source,
                            null,
                            calculator,
                            source.position(),
                            4,
                            false,
                            Explosion.BlockInteraction.KEEP);
            blast.explode();
            test.assertTrue(calculator.damaged == target, "Invoke the custom damage callback");
            test.assertValueEqual(
                    target.getDeltaMovement(), new Vec3(0.375, 0, 0), "Custom knockback");
        }
        test.succeed();
    }

    private static final class HalfKnockback extends ExplosionDamageCalculator {
        private Entity damaged;

        @Override
        public float getEntityDamageAmount(Explosion explosion, Entity target, float exposure) {
            damaged = target;
            return super.getEntityDamageAmount(explosion, target, exposure);
        }

        @Override
        public float getKnockbackMultiplier(Entity target) {
            return 0.5F;
        }
    }

    @GameTest
    public void preserveTntKnockback(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.inAir(helper)) {
            checkPush(helper, fixture, 0);
        }
        helper.succeed();
    }

    @GameTest
    public void preserveKnockbackAcrossSectionBoundary(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.atSectionBoundary(helper)) {
            checkPush(helper, fixture, -1);
        }
        helper.succeed();
    }

    @GameTest
    public void redirectFireballAlongsidePrimedTnt(GameTestHelper helper) {
        var level = helper.getLevel();
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var center = Vec3.atCenterOf(fixture.origin());
            var owner = new IronGolem(EntityTypes.IRON_GOLEM, level);
            owner.setPos(center.add(12, 0, 0));
            fixture.spawn(owner);
            var source = new PrimedTnt(level, center.x, center.y, center.z, owner);
            var target = fixture.spawn(fixture.charge(2, 0, 0));
            var fireball = new LargeFireball(EntityTypes.FIREBALL, level);
            fireball.setPos(center.add(-2, 0, 0));
            fixture.spawn(fireball);
            fixture.explode(source, Explosion.BlockInteraction.KEEP);
            helper.assertTrue(fireball.getOwner() == owner, "Fireball redirected by the TNT owner");
            helper.assertValueEqual(target.getDeltaMovement(), new Vec3(0.75, 0, 0), "TNT push");
        }
        helper.succeed();
    }

    @GameTest
    public void preserveDamageToLivingTargets(GameTestHelper helper) {
        try (var fixture = ExplosionFixture.inAir(helper)) {
            var golem = new IronGolem(EntityTypes.IRON_GOLEM, helper.getLevel());
            var source = fixture.charge(0, 0, 0);
            golem.setPos(source.position().add(2, 0, 0));
            fixture.spawn(golem);
            float health = golem.getHealth();
            int damage = GameTestPaths.damageCalls;
            int sight = GameTestPaths.sightChecks;
            fixture.explode(source, Explosion.BlockInteraction.KEEP);
            helper.assertValueEqual(
                    GameTestPaths.damageCalls - damage, 1, "Golem damage calculation");
            helper.assertValueEqual(GameTestPaths.sightChecks - sight, 1, "Golem sight check");
            // At full exposure and two blocks away, impact is 0.75
            helper.assertValueEqual(health - golem.getHealth(), 37.75F, "Golem damage");
        }
        helper.succeed();
    }

    private static void checkPush(GameTestHelper helper, ExplosionFixture fixture, double x) {
        var target = fixture.spawn(fixture.charge(x + 2, 0, 0));
        int damage = GameTestPaths.damageCalls;
        int sight = GameTestPaths.sightChecks;
        fixture.explode(fixture.charge(x, 0, 0), Explosion.BlockInteraction.KEEP);
        helper.assertValueEqual(
                GameTestPaths.damageCalls - damage,
                GameTestPaths.enabled("mixin.explosiondamage") ? 0 : 1,
                "TNT damage calculations");
        helper.assertValueEqual(
                GameTestPaths.sightChecks - sight,
                GameTestPaths.enabled("mixin.explosionvisibility") ? 0 : 1,
                "TNT sight checks");
        // Full exposure at distance two and radius four gives 1 - 2/8
        helper.assertValueEqual(target.getDeltaMovement(), new Vec3(0.75, 0, 0), "TNT push");
        helper.assertFalse(target.isRemoved(), "TNT remains primed");
    }
}
