package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import io.github.smolblackhole.takt.gametest.fixtures.TestEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class TntFloorTests {
    private static final Vec3 FALL = new Vec3(5, -2, 3);

    @GameTest
    public void landBeforeMovingAcrossOpenFloor(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var floor = fixture.origin().below();
            fixture.set(floor, Blocks.OBSIDIAN);
            fixture.set(floor.east(4), Blocks.STONE);
            var charge = fixture.charge(0, 0, 0);
            var start = charge.position();
            var query = charge.getBoundingBox().expandTowards(FALL);
            var shapes = Entity.collectAllColliders(charge, test.getLevel(), query);
            test.assertValueEqual(shapes.size(), 2, "General query still returns both cubes");

            int before = GameTestPaths.tntFloorSweeps;
            charge.move(MoverType.SELF, FALL);
            test.assertValueEqual(charge.position(), start.add(5, -0.5, 3), "Land then travel");
            test.assertTrue(charge.onGround(), "Vertical collision with the starting floor");
            test.assertValueEqual(
                    GameTestPaths.tntFloorSweeps - before,
                    GameTestPaths.enabled("mixin.tnt.stacks") ? 1 : 0,
                    "Narrow the movement sweep only");
        }
        test.succeed();
    }

    @GameTest
    public void stopAtBoatBeyondStartingColumn(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test);
                var targets = new TestEntities(test)) {
            fixture.set(fixture.origin().below(), Blocks.STONE);
            var charge = fixture.charge(0, 0, 0);
            var boat = targets.spawnBoat(new BlockPos(2, 1, 2));
            boat.setPos(charge.position().add(3, -0.5, 0));
            charge.move(MoverType.SELF, FALL);
            test.assertTrue(charge.horizontalCollision, "Hit the boat after landing");
            test.assertTrue(
                    Math.abs(charge.getBoundingBox().maxX - boat.getBoundingBox().minX) < 1.0E-7,
                    "Stop at the hull");
        }
        test.succeed();
    }

    @GameTest
    public void preserveWallsFencesAndMissingSupport(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var origin = fixture.origin();
            int before = GameTestPaths.tntFloorSweeps;
            var falling = fixture.charge(0, 0, 0);
            var end = falling.position().add(FALL);
            falling.move(MoverType.SELF, FALL);
            test.assertValueEqual(falling.position(), end, "No floor");

            fixture.set(origin.below(), Blocks.STONE);
            fixture.set(origin.east(3), Blocks.STONE);
            var wall = fixture.charge(0, 0, 0);
            wall.move(MoverType.SELF, FALL);
            test.assertTrue(
                    wall.horizontalCollision && wall.getX() < origin.getX() + 3,
                    "Wall above floor");
            fixture.set(origin.east(3), Blocks.AIR);
            fixture.set(origin.east(3).below(), Blocks.OAK_FENCE);
            var fence = fixture.charge(0, 0, 0);
            fence.move(MoverType.SELF, FALL);
            test.assertTrue(
                    fence.horizontalCollision && fence.getX() < origin.getX() + 3.5,
                    "Fence reaches above floor");
            test.assertValueEqual(GameTestPaths.tntFloorSweeps, before, "Keep the full sweep");
        }
        test.succeed();
    }
}
