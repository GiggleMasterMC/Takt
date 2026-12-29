package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.features.tnt.TntStack;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionChainTests {
    @GameTest
    public void primeOneChargeAndDetonateOnItsOwnTick(GameTestHelper test) {
        var level = test.getLevel();
        try (var fixture = ExplosionFixture.inAir(test)) {
            var next = fixture.origin().east();
            fixture.set(next, Blocks.TNT);
            level.getRandom().setSeed(17);
            fixture.explode(fixture.charge(0, 0, 0), Explosion.BlockInteraction.DESTROY);
            var charges = level.getEntitiesOfClass(PrimedTnt.class, new AABB(next).inflate(1));
            try {
                test.assertValueEqual(charges.size(), 1, "One chain charge");
                var charge = charges.getFirst();
                test.assertTrue(level.getBlockState(next).isAir(), "Primed TNT block removed");
                test.assertTrue(charge.getFuse() > 0 && charge.getFuse() < 80, "Shortened fuse");
                var target = fixture.spawn(fixture.charge(3, 0, 0));
                charge.setDeltaMovement(Vec3.ZERO);
                charge.setFuse(2);
                charge.tick();
                test.assertFalse(charge.isRemoved(), "Charge waits for fuse");
                test.assertValueEqual(target.getDeltaMovement(), Vec3.ZERO, "No early impulse");
                charge.tick();
                test.assertTrue(charge.isRemoved(), "Charge detonated");
                test.assertTrue(
                        target.getDeltaMovement().x > 0, "New target hit by second explosion");
            } finally {
                charges.forEach(PrimedTnt::discard);
            }
        }
        test.succeed();
    }

    @GameTest
    public void recheckTheWallAndMovedChargeAfterDetonation(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var first = fixture.charge(0, 0, 0);
            var second = fixture.spawn(fixture.charge(-1, 0, 0));
            var behind = fixture.spawn(fixture.charge(3, 0, 0));
            var wall = fixture.origin().east();
            fixture.set(wall, Blocks.GLASS);
            for (int i = 0; i < TntStack.MIN_SIZE; i++) {
                fixture.spawn(fixture.charge(0, 0, 2));
            }
            test.getLevel().getRandom().setSeed(17);
            fixture.explode(first, Explosion.BlockInteraction.DESTROY);
            test.assertTrue(
                    test.getLevel().getBlockState(wall).isAir(), "First blast broke the glass");
            test.assertValueEqual(
                    behind.getDeltaMovement(), Vec3.ZERO, "Glass still shielded the first hit");
            test.assertValueEqual(
                    second.getDeltaMovement(), new Vec3(-0.875, 0, 0), "First impulse");

            second.setPos(second.position().add(second.getDeltaMovement()));
            second.discard();
            fixture.explode(second, Explosion.BlockInteraction.KEEP);
            test.assertValueEqual(
                    behind.getDeltaMovement(),
                    new Vec3(0.390625, 0, 0),
                    "New origin and open path");
        }
        test.succeed();
    }

    @GameTest
    public void keepOuterTargetsDuringANestedBlast(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var outer = fixture.charge(0, 0, 0);
            var inner = fixture.charge(1, 0, 0);
            var arrival = fixture.charge(3, 0, 0);
            var trigger =
                    new PrimedTnt(
                            test.getLevel(), outer.getX() - 1, outer.getY(), outer.getZ(), null) {
                        private boolean triggered;

                        @Override
                        public void pushFromExplosion(Vec3 delta) {
                            if (!triggered) {
                                triggered = true;
                                fixture.spawn(arrival);
                                fixture.explode(inner, Explosion.BlockInteraction.KEEP);
                            }
                            super.pushFromExplosion(delta);
                        }
                    };
            fixture.spawn(trigger);
            for (int i = 0; i < TntStack.MIN_SIZE; i++) {
                fixture.spawn(fixture.charge(0, 0, 2));
            }
            var last = fixture.spawn(fixture.charge(2, 0, 0));
            fixture.explode(outer, Explosion.BlockInteraction.KEEP);
            test.assertValueEqual(
                    arrival.getDeltaMovement(),
                    new Vec3(0.75, 0, 0),
                    "Only the inner list includes the arrival");
            test.assertValueEqual(
                    last.getDeltaMovement(),
                    new Vec3(1.625, 0, 0),
                    "Resume the outer list after the nested hit");
        }
        test.succeed();
    }
}
