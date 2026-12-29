package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.features.tnt.TntExplosion;
import io.github.smolblackhole.takt.features.tnt.TntStack;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.TestRoster;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.level.EntityBasedExplosionDamageCalculator;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;

public final class ExplosionDamageTests {

    @GameTest
    public void preserveLiveHitsAcrossOutcomeReservation(GameTestHelper test) {
        checkLiveHits(test, 0);
    }

    @GameTest
    public void preserveLiveHitsAfterEarlyMisses(GameTestHelper test) {
        checkLiveHits(test, 10);
    }

    private static void checkLiveHits(GameTestHelper test, int misses) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var source = fixture.charge(0, 0, 0);
            var candidates = new ArrayList<Entity>();
            for (int i = 0; i < TntStack.MIN_SIZE; i++) {
                candidates.add(fixture.charge(i < misses ? 9 : 2, 0, 0));
            }
            var moved = candidates.get(misses + 10);
            class Recorder implements TntExplosion.Hooks, TntExplosion.Outcome {

                final ArrayList<Entity> hits = new ArrayList<>();
                final ArrayList<Entity> pushes = new ArrayList<>();

                @Override
                public List<?> takt$carpetOutcome() {
                    return hits;
                }

                @Override
                public void takt$push(Entity target, Vec3 impulse) {
                    pushes.add(target);
                    test.assertValueEqual(impulse, new Vec3(0.75, 0, 0), "Ordered impulse");
                }

                @Override
                public void takt$hit(Entity target, Entity owner) {
                    hits.add(target);
                    if (hits.size() == 10) {
                        moved.setPos(owner.position().add(12, 0, 0));
                    }
                }
            }
            var recorder = new Recorder();
            var calculator = new ExplosionDamageCalculator();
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
            new TntExplosion(blast, calculator, recorder)
                    .hurtEntities(candidates.iterator(), candidates);
            var expected = new ArrayList<>(candidates.subList(misses, candidates.size()));
            expected.remove(moved);
            test.assertValueEqual(recorder.pushes, expected, "Push each current target once");
            test.assertValueEqual(recorder.hits, expected, "Preserve outcome order after a move");
        }
        test.succeed();
    }

    @GameTest
    public void preserveForeignCalculatorDamage(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var source = fixture.charge(0, 0, 0);
            var target = fixture.spawn(fixture.charge(2, 0, 0));
            var calculator = new EntityBasedExplosionDamageCalculator(fixture.charge(4, 0, 0));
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
            int calls = GameTestPaths.damageCalls;
            blast.explode();
            test.assertValueEqual(
                    GameTestPaths.damageCalls - calls, 1, "Keep the supplied damage callback");
            test.assertValueEqual(
                    target.getDeltaMovement(), new Vec3(0.75, 0, 0), "Foreign calculator impulse");
        }
        test.succeed();
    }

    @GameTest
    public void preserveDirectionWhenTheRangeChanges(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var source = fixture.charge(0, 0, 0);
            var center = fixture.spawn(fixture.charge(0, 0, 0));
            var tiny = fixture.spawn(fixture.charge(0, 0, 0.000001));
            var diagonal = fixture.spawn(fixture.charge(3, 0, 4));
            var rounded = fixture.spawn(fixture.charge(1, 0, 1));
            var changed = fixture.spawn(fixture.charge(-2, 0, 0));
            GameTestPaths.adjustedRange = changed;
            try {
                fixture.explode(source, Explosion.BlockInteraction.KEEP);
            } finally {
                GameTestPaths.adjustedRange = null;
            }
            test.assertValueEqual(
                    center.getDeltaMovement(), Vec3.ZERO, "No direction at the center");
            test.assertValueEqual(
                    tiny.getDeltaMovement(), Vec3.ZERO, "Below the vanilla float cutoff");
            test.assertValueEqual(
                    diagonal.getDeltaMovement(), new Vec3(0.6, 0, 0.8).scale(0.375), "Exact root");
            var delta = rounded.position().subtract(source.position());
            test.assertValueEqual(
                    rounded.getDeltaMovement(),
                    delta.normalize().scale(1 - Math.sqrt(2) / 8),
                    "Rounded root");
            test.assertValueEqual(
                    changed.getDeltaMovement(),
                    new Vec3(-0.5, 0, 0),
                    "Patched range keeps the original direction");
        }
        test.succeed();
    }

    @GameTest
    public void honorCancelledBlastsEditedListsAndCancelledPushes(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var source = fixture.charge(0, 0, 0);
            var removed = fixture.spawn(fixture.charge(1, 0, 0));
            var blocked = fixture.spawn(fixture.charge(2, 0, 0));
            var last = fixture.spawn(fixture.charge(3, 0, 0));
            int checks = GameTestPaths.sightChecks;
            var rng = test.getLevel().getRandom();
            GameTestPaths.cancelledBlast = source;
            try {
                rng.setSeed(17);
                fixture.explode(source, Explosion.BlockInteraction.DESTROY);
                test.assertValueEqual(
                        rng.nextLong(), RandomSource.create(17).nextLong(), "Cancelled RNG");
                test.assertValueEqual(last.getDeltaMovement(), Vec3.ZERO, "Cancelled blast");
                test.assertValueEqual(
                        GameTestPaths.sightChecks, checks, "No exposure for cancelled blast");
                GameTestPaths.cancelledBlast = null;
                GameTestPaths.omittedTarget = removed;
                GameTestPaths.cancelledPush = blocked;
                fixture.explode(source, Explosion.BlockInteraction.KEEP);
            } finally {
                GameTestPaths.cancelledBlast = null;
                GameTestPaths.omittedTarget = null;
                GameTestPaths.cancelledPush = null;
            }
            test.assertValueEqual(
                    removed.getDeltaMovement(), Vec3.ZERO, "Target removed before hits");
            test.assertValueEqual(blocked.getDeltaMovement(), Vec3.ZERO, "Cancelled impulse");
            test.assertValueEqual(last.getDeltaMovement(), new Vec3(0.625, 0, 0), "Next impulse");
        }
        test.succeed();
    }

    @GameTest
    public void preservePortalAndSubclassCallbacks(GameTestHelper test) {
        int loops = GameTestPaths.tntLoops;
        try (var fixture = ExplosionFixture.inAir(test)) {
            var level = test.getLevel();
            var source = fixture.charge(0, 0, 0);
            var target = fixture.spawn(fixture.charge(2, 0, 0));
            int before = GameTestPaths.damageCalls;
            new ServerExplosion(
                            level,
                            source,
                            null,
                            PrimedTnt.USED_PORTAL_DAMAGE_CALCULATOR,
                            source.position(),
                            4,
                            false,
                            Explosion.BlockInteraction.KEEP)
                    .explode();
            test.assertValueEqual(
                    target.getDeltaMovement(), new Vec3(0.75, 0, 0), "Portal TNT push");
            var custom = new PrimedTnt(EntityTypes.TNT, level) {};
            custom.setPos(source.position());
            int rays = GameTestPaths.sightChecks;
            fixture.explode(custom, Explosion.BlockInteraction.KEEP);
            test.assertValueEqual(
                    GameTestPaths.sightChecks - rays, 1, "Subclass uses the installed raycast");
            test.assertValueEqual(
                    target.getDeltaMovement(), new Vec3(1.5, 0, 0), "Custom source push");
            test.assertValueEqual(GameTestPaths.damageCalls - before, 2, "Both damage callbacks");
            test.assertValueEqual(
                    GameTestPaths.tntLoops, loops, "Portal and subclass use original loop");
        }
        test.succeed();
    }

    @GameTest
    public void recordPlayerImpulseFromEyePosition(GameTestHelper test) throws IOException {
        try (var fixture = ExplosionFixture.inAir(test);
                var roster = new TestRoster(test)) {
            var player = roster.connect(0);
            var source = fixture.charge(0, 0, 0);
            player.setPos(source.position().add(6, 0, 0));
            player.setDeltaMovement(Vec3.ZERO);
            var impulse =
                    player.getEyePosition().subtract(source.position()).normalize().scale(0.25);
            var blast =
                    new ServerExplosion(
                            test.getLevel(),
                            source,
                            null,
                            null,
                            source.position(),
                            4,
                            false,
                            Explosion.BlockInteraction.KEEP);
            blast.explode();
            test.assertValueEqual(
                    blast.getHitPlayers().get(player), impulse, "Player packet impulse");
            test.assertValueEqual(player.getDeltaMovement(), impulse, "Player velocity");
        }
        test.succeed();
    }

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
            test.assertTrue(
                    expected.contains(edge), "Reference query missed the adjacent section edge");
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
        int loops = GameTestPaths.tntLoops;
        var target = fixture.spawn(fixture.charge(x + 2, 0, 0));
        int damage = GameTestPaths.damageCalls;
        int sight = GameTestPaths.sightChecks;
        fixture.explode(fixture.charge(x, 0, 0), Explosion.BlockInteraction.KEEP);
        helper.assertValueEqual(
                GameTestPaths.tntLoops - loops,
                GameTestPaths.enabled("mixin.tnt.visibility") ? 1 : 0,
                "Eligible TNT loop");
        helper.assertValueEqual(
                GameTestPaths.damageCalls - damage,
                GameTestPaths.enabled("mixin.tnt.damage") ? 0 : 1,
                "TNT damage calculations");
        helper.assertValueEqual(
                GameTestPaths.sightChecks - sight,
                GameTestPaths.enabled("mixin.tnt.visibility") ? 0 : 1,
                "TNT sight checks");
        // Full exposure at distance two and radius four gives 1 - 2/8
        helper.assertValueEqual(target.getDeltaMovement(), new Vec3(0.75, 0, 0), "TNT push");
        helper.assertFalse(target.isRemoved(), "TNT remains primed");
    }
}
