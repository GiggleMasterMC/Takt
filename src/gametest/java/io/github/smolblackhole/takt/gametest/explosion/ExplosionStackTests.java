package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.features.explosionstacks.TntBlastBox;
import io.github.smolblackhole.takt.features.explosionstacks.TntStack;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Continuation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionStackTests {
    @GameTest
    public void preserveOrderAcrossLastNonCharge(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var first = fixture.charge(0, 0, 0);
            var golem = new IronGolem(EntityTypes.IRON_GOLEM, test.getLevel());
            var next = fixture.charge(0, 0, 0);
            section.add(first);
            section.add(golem);
            section.add(next);
            for (int i = 3; i < TntStack.MIN_SIZE; i++) {
                section.add(fixture.charge(0, 0, 0));
            }
            var box = new TntBlastBox(first.getBoundingBox());
            for (int offset : new int[] {4, 0}) {
                golem.setPos(first.position().add(offset, 0, 0));
                var seen = new ArrayList<Entity>();
                var result =
                        section.getEntities(
                                box,
                                target -> {
                                    seen.add(target);
                                    return Continuation.abortIf(target == next);
                                });
                var expected = offset == 0 ? List.of(first, golem, next) : List.of(first, next);
                test.assertValueEqual(seen, expected, "Filter the golem in section order");
                test.assertValueEqual(result, Continuation.ABORT, "Stop in the TNT suffix");
            }
        }
        test.succeed();
    }

    @GameTest
    public void preserveAbortAndStrictFaceContact(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var first = fixture.charge(0, 0, 0);
            section.add(first);
            var edge = fixture.charge(1, 0, 0);
            section.add(edge);
            for (int i = 2; i < TntStack.MIN_SIZE; i++) {
                section.add(fixture.charge(1, 0, 0));
            }
            var a = first.getBoundingBox();
            var b = edge.getBoundingBox();
            var seen = new ArrayList<Entity>();
            var result =
                    section.getEntities(
                            new TntBlastBox(a.minmax(b)),
                            target -> {
                                seen.add(target);
                                return Continuation.abortIf(target == edge);
                            });
            test.assertValueEqual(
                    result, Continuation.ABORT, "Propagate early abort on a full hit");
            test.assertValueEqual(seen, List.of(first, edge), "Stop at the second charge");
            seen.clear();
            var partial = new TntBlastBox(a.minX, a.minY, a.minZ, b.minX, a.maxY, a.maxZ);
            section.getEntities(
                    partial,
                    target -> {
                        seen.add(target);
                        return Continuation.CONTINUE;
                    });
            test.assertValueEqual(seen, List.of(first), "Touching a face is not an intersection");
        }
        test.succeed();
    }

    @GameTest
    public void recheckChargesMovedByEarlierCallbacks(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            checkMovement(test, fixture, 0);
            checkMovement(test, fixture, 4);
        }
        test.succeed();
    }

    private static void checkMovement(GameTestHelper test, ExplosionFixture fixture, int offset) {
        var section = new EntitySection<>(Entity.class, Visibility.TICKING);
        var first = new IronGolem(EntityTypes.IRON_GOLEM, test.getLevel());
        var moving = fixture.charge(0, 0, 0);
        first.setPos(moving.position().add(offset, 0, 0));
        section.add(first);
        section.add(moving);
        for (int i = 2; i < TntStack.MIN_SIZE; i++) {
            section.add(fixture.charge(0, 0, 0));
        }
        var seen = new ArrayList<Entity>();
        var box = new TntBlastBox(first.getBoundingBox());
        section.getEntities(
                box,
                target -> {
                    seen.add(target);
                    if (target == first) {
                        moving.setPos(moving.position().add(4, 0, 0));
                    }
                    return Continuation.abortIf(seen.size() == 2);
                });
        test.assertTrue(seen.size() == 2 && seen.getFirst() == first, "Resume after the golem");
        test.assertValueEqual(seen.getLast() == moving, offset == 4, "Use the updated TNT box");
    }

    @GameTest
    public void preserveMixedTargetsWhenChargesMoveOrLeave(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var first = golem(test, fixture);
            fillStack(fixture);
            var last = golem(test, fixture);
            var moving = fixture.spawn(fixture.charge(0, 0, 0));
            var box = new TntBlastBox(first.getBoundingBox());
            checkTargets(test, box, first, last);

            moving.setPos(first.position());
            checkTargets(test, box, first, last, moving);
            moving.discard();
            checkTargets(test, box, first, last);

            var added = fixture.spawn(fixture.charge(4, 0, 0));
            checkTargets(test, box, first, last, added);
            first.discard();
            checkTargets(test, box, last, added);
            added.discard();
            checkTargets(test, box, last);
        }
        test.succeed();
    }

    @GameTest
    public void honorBoxChangesWithoutSectionMovement(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            fillStack(fixture);
            var target = fixture.spawn(fixture.charge(0, 0, 0));
            var box = new TntBlastBox(target.getBoundingBox().move(4, 0, 0));
            checkTargets(test, box);
            target.setBoundingBox(target.getBoundingBox().expandTowards(4, 0, 0));
            checkTargets(test, box, target);
        }
        test.succeed();
    }

    @GameTest
    public void preserveCustomBoxIntersection(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            fillStack(fixture);
            var target = fixture.spawn(fixture.charge(0, 0, 0));
            var original = target.getBoundingBox();
            target.setBoundingBox(
                    new AABB(
                            original.minX,
                            original.minY,
                            original.minZ,
                            original.maxX,
                            original.maxY,
                            original.maxZ) {
                        @Override
                        public boolean intersects(AABB other) {
                            return true;
                        }
                    });
            checkTargets(test, new TntBlastBox(original.move(4, 0, 0)), target);
        }
        test.succeed();
    }

    private static void fillStack(ExplosionFixture fixture) {
        for (int i = 0; i < TntStack.MIN_SIZE; i++) {
            fixture.spawn(fixture.charge(0, 0, 0));
        }
    }

    private static IronGolem golem(GameTestHelper test, ExplosionFixture fixture) {
        var golem = new IronGolem(EntityTypes.IRON_GOLEM, test.getLevel());
        golem.setPos(Vec3.atCenterOf(fixture.origin()).add(4, 0, 0));
        return fixture.spawn(golem);
    }

    private static void checkTargets(GameTestHelper test, TntBlastBox box, Entity... expected) {
        var actual = test.getLevel().getEntities((Entity) null, box);
        test.assertValueEqual(actual, List.of(expected), "Ordered explosion targets");
    }
}
