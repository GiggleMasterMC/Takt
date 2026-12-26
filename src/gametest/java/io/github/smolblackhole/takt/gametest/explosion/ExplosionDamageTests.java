package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;

public final class ExplosionDamageTests {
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
