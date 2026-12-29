package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.features.tnt.ExplosionQuery;
import io.github.smolblackhole.takt.features.tnt.TntBlastBox;
import io.github.smolblackhole.takt.features.tnt.TntStack;
import io.github.smolblackhole.takt.gametest.GameTestPaths;
import io.github.smolblackhole.takt.gametest.fixtures.ExplosionFixture;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.Continuation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ExplosionStackTests {
    private static final class Targets extends ArrayList<Entity> {
        int reserved;

        @Override
        public void ensureCapacity(int count) {
            reserved += count;
            super.ensureCapacity(count);
        }
    }

    private static Targets collect(EntitySection<Entity> section, AABB area) {
        var targets = new Targets();
        var box =
                GameTestPaths.enabled("mixin.tnt.targets")
                        ? new ExplosionQuery(area, targets)
                        : new TntBlastBox(area);
        section.getEntities(
                box,
                entity -> {
                    targets.add(entity);
                    return Continuation.CONTINUE;
                });
        return targets;
    }

    @GameTest
    public void retainVelocitySnapshotsAcrossStackedPushes(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            fillStack(fixture);
            var first = fixture.spawn(fixture.charge(0, 0, 0));
            var second = fixture.spawn(fixture.charge(0, 0, 0));
            var cancelled = fixture.spawn(fixture.charge(0, 0, 0));
            GameTestPaths.cancelledPush = cancelled;
            try {
                fixture.explode(fixture.charge(-2, 0, 0), Explosion.BlockInteraction.KEEP);
            } finally {
                GameTestPaths.cancelledPush = null;
            }
            var saved = first.getDeltaMovement();
            test.assertValueEqual(saved, new Vec3(0.75, 0, 0), "Initial push");
            test.assertValueEqual(cancelled.getDeltaMovement(), Vec3.ZERO, "Cancelled push");
            test.assertValueEqual(second.getDeltaMovement(), saved, "Equal impulse");
            if (GameTestPaths.enabled("mixin.tnt.stacks")) {
                test.assertTrue(saved == second.getDeltaMovement(), "Shared immutable result");
            }
            first.push(0.25, 0, 0);
            test.assertValueEqual(first.getDeltaMovement(), new Vec3(1, 0, 0), "Cumulative push");
            test.assertValueEqual(saved, new Vec3(0.75, 0, 0), "Snapshot kept by a hook");
            test.assertValueEqual(second.getDeltaMovement(), saved, "Other charge stays put");
            second.push(0.25, 0.5, 0);
            first.push(0, 0.5, -0.5);
            test.assertValueEqual(second.getDeltaMovement(), new Vec3(1, 0.5, 0), "Different Y");
            test.assertValueEqual(first.getDeltaMovement(), new Vec3(1, 0.5, -0.5), "Different Z");
            second.push(0, 0, -0.5);
            test.assertValueEqual(second.getDeltaMovement(), first.getDeltaMovement(), "Same sum");
            if (GameTestPaths.enabled("mixin.tnt.stacks")) {
                test.assertTrue(
                        first.getDeltaMovement() == second.getDeltaMovement(), "Share again");
            }
            first.setDeltaMovement(new Vec3(-0.0, 1, 0));
            first.push(-0.0, 0, 0);
            second.setDeltaMovement(new Vec3(0, 1, 0));
            second.push(-0.0, 0, 0);
            test.assertValueEqual(
                    Double.doubleToRawLongBits(first.getDeltaMovement().x),
                    Long.MIN_VALUE,
                    "Negative zero");
            test.assertValueEqual(
                    Double.doubleToRawLongBits(second.getDeltaMovement().x), 0L, "Positive zero");
        }
        test.succeed();
    }

    @GameTest
    public void preserveDistinctPushesWhenVelocitySlotsFill(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var first = fixture.charge(0, 0, 0);
            section.add(first);
            // More distinct first impulses than the stack's 256 slots
            for (int i = 0; i < 256; i++) section.add(fixture.charge(0, 0, 0));
            var charges = collect(section, first.getBoundingBox());
            test.assertValueEqual(charges.size(), 257, "All charges in the stack");
            for (int i = 0; i < charges.size(); i++) {
                charges.get(i).push(i / 512.0, 0, 0);
            }
            for (int i = 0; i < charges.size(); i++) {
                var charge = charges.get(i);
                double x = i / 512.0;
                test.assertValueEqual(charge.getDeltaMovement(), new Vec3(x, 0, 0), "First push");
                charge.push(0, 0.25, 0);
                test.assertValueEqual(
                        charge.getDeltaMovement(), new Vec3(x, 0.25, 0), "Reused slot");
            }
        }
        test.succeed();
    }

    @GameTest
    public void classifyPartialStacksInStorageOrder(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var entries = new ArrayList<Entity>();
            // A full group, a miss and two entries straddling the query
            for (int i = 0; i < 130; i++) {
                var charge = fixture.charge(i < 64 || i == 129 ? 0 : 4, 0, 0);
                entries.add(charge);
                section.add(charge);
            }
            var area = entries.getFirst().getBoundingBox();
            int visits = GameTestPaths.partialStackVisits;
            int checks = GameTestPaths.partialBoxChecks;
            var expected = new ArrayList<>(entries.subList(0, 64));
            expected.add(entries.getLast());
            test.assertValueEqual(
                    collect(section, area), expected, "Include bit 63 and the last slot");
            boolean indexed = GameTestPaths.enabled("mixin.tnt.stacks");
            test.assertValueEqual(
                    GameTestPaths.partialStackVisits - visits,
                    indexed ? 1 : 0,
                    "Partial traversal");
            test.assertValueEqual(
                    GameTestPaths.partialBoxChecks - checks,
                    indexed ? 2 : 0,
                    "Check only the tail");

            var origin = entries.getFirst().position();
            entries.get(64).setPos(origin);
            entries.get(63).setPos(origin.add(4, 0, 0));
            section.remove(entries.remove(3));
            var added = fixture.charge(0, 0, 0);
            section.add(added);
            entries.add(added);
            checkOrder(test, section, entries, area);
        }
        test.succeed();
    }

    @GameTest
    public void reservePartialStacksFromActualHits(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var isolated = fixture.charge(4, 0, 0);
            section.add(isolated);
            var expected = new ArrayList<Entity>();
            for (int i = 1; i < TntStack.MIN_SIZE; i++) {
                boolean hit = i == 1 || i >= Long.SIZE;
                var charge = fixture.charge(hit ? 0 : -4, 0, 0);
                section.add(charge);
                if (hit) expected.add(charge);
            }
            var sparse = collect(section, isolated.getBoundingBox());
            test.assertValueEqual(sparse, List.of(isolated), "Single isolated hit");
            test.assertValueEqual(sparse.reserved, 0, "Skip sparse reservations");

            var edge = expected.getFirst().getBoundingBox().move(0.75, 0, 0);
            var dense = collect(section, edge);
            test.assertValueEqual(dense, expected, "One edge hit before the dense group");
            boolean indexed =
                    GameTestPaths.enabled("mixin.tnt.targets")
                            && GameTestPaths.enabled("mixin.tnt.stacks");
            test.assertValueEqual(
                    dense.reserved, indexed ? TntStack.MIN_SIZE : 0, "Reserve once for edge hits");
        }
        test.succeed();
    }

    @GameTest
    public void resumePartialStackAfterNestedMovement(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var first = fixture.charge(0, 0, 0);
            var leaving = fixture.charge(0, 0, 0);
            section.add(first);
            section.add(leaving);
            for (int i = 2; i < 128; i++) section.add(fixture.charge(4, 0, 0));
            var arriving = fixture.charge(4, 0, 0);
            section.add(arriving);
            section.add(fixture.charge(0, 0, 0));
            var area = new TntBlastBox(first.getBoundingBox());
            var seen = new ArrayList<Entity>();
            var result =
                    section.getEntities(
                            area,
                            entry -> {
                                seen.add(entry);
                                if (entry == first) {
                                    leaving.setPos(arriving.position());
                                    arriving.setPos(first.position());
                                    test.assertValueEqual(
                                            collect(section, area).get(1),
                                            arriving,
                                            "Nested query sees movement");
                                }
                                return Continuation.abortIf(entry == arriving);
                            });
            test.assertValueEqual(result, Continuation.ABORT, "Abort before the trailing target");
            test.assertValueEqual(seen, List.of(first, arriving), "No repeats or stale slots");
        }
        test.succeed();
    }

    @GameTest
    public void reserveRoomForMovedChargesOnFullOverlap(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var moving = fixture.charge(0, 0, 0);
            section.add(moving);
            for (int i = 0; i < TntStack.MIN_SIZE; i++) {
                section.add(fixture.charge(0, 0, 0));
            }
            var area = moving.getBoundingBox();
            // Clip every box without including any center
            var edge = area.move(0.75, 0, 0);
            var first = collect(section, edge);
            int capacity = GameTestPaths.enabled("mixin.tnt.targets") ? first.size() : 0;
            test.assertValueEqual(first.size(), TntStack.MIN_SIZE + 1, "Overlapping faces");
            test.assertValueEqual(
                    first.reserved,
                    GameTestPaths.enabled("mixin.tnt.stacks") ? capacity : 0,
                    "One full-hit reservation");
            moving.setPos(moving.position().add(0.125, 0, 0));
            var shifted = collect(section, area);
            test.assertValueEqual(shifted, first, "A small move keeps every target in range");
            test.assertValueEqual(shifted.reserved, capacity, "Leave room for the moved TNT");
            moving.setPos(moving.position().add(4, 0, 0));
            var full = collect(section, area);
            test.assertValueEqual(full.size(), TntStack.MIN_SIZE, "Exclude moved TNT");
            test.assertValueEqual(
                    full.reserved, capacity, "Reserve once without rechecking individual boxes");
            var miss = collect(section, area.move(4, 0, 0));
            test.assertValueEqual(miss, List.of(moving), "Moved TNT outside the envelope");
            test.assertValueEqual(miss.reserved, 0, "Miss needs no capacity hint");
        }
        test.succeed();
    }

    @GameTest
    public void skipSamplingEvenWhenMovedChargesWouldFillTheSample(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var moving = new ArrayList<Entity>();
            for (int i = 0; i < 8; i++) {
                moving.add(fixture.charge(0, 0, 0));
            }
            moving.forEach(section::add);
            for (int i = 0; i < TntStack.MIN_SIZE; i++) {
                section.add(fixture.charge(0, 0, 0));
            }
            var area = moving.getFirst().getBoundingBox();
            collect(section, area);
            for (var charge : moving.reversed()) {
                charge.setPos(charge.position().add(4, 0, 0));
            }
            var outside = area.move(4, 0, 0);
            var hits = collect(section, outside);
            test.assertValueEqual(hits, moving, "Visit moved charges in original order");
            boolean sample =
                    GameTestPaths.enabled("mixin.tnt.targets")
                            && !GameTestPaths.enabled("mixin.tnt.stacks");
            test.assertValueEqual(
                    hits.reserved,
                    sample ? TntStack.MIN_SIZE + 8 : 0,
                    "Skip the sample on a known miss");
            var seen = new ArrayList<Entity>();
            var result =
                    section.getEntities(
                            new TntBlastBox(outside),
                            entity -> {
                                seen.add(entity);
                                return Continuation.abortIf(seen.size() == 2);
                            });
            test.assertValueEqual(result, Continuation.ABORT, "Stop in the moved list");
            test.assertValueEqual(seen, moving.subList(0, 2), "First two moved charges");
        }
        test.succeed();
    }

    @GameTest
    public void preserveOrderAcrossSparseMovementAndOverflow(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            var section = new EntitySection<>(Entity.class, Visibility.TICKING);
            var entries = new ArrayList<Entity>();
            for (int i = 0; i < 2 * TntStack.MIN_SIZE; i++) {
                entries.add(
                        i == 43
                                ? new IronGolem(EntityTypes.IRON_GOLEM, test.getLevel())
                                : fixture.charge(0, 0, 0));
            }
            var origin = entries.getFirst().position();
            var area = entries.getFirst().getBoundingBox();
            entries.get(43).setPos(origin.add(4, 0, 0));
            entries.forEach(section::add);
            collect(section, area);
            section.remove(entries.remove(20));
            var added = fixture.charge(4, 0, 0);
            entries.add(added);
            section.add(added);
            for (int i = 63; i >= 1; i -= 2) {
                entries.get(i).setPos(origin.add(3, 0, 0));
                entries.get(i).setPos(origin.add(4, 0, 0));
            }
            checkOrder(test, section, entries, area);
            section.remove(entries.remove(1));
            for (int i = 80; i < 160; i++) {
                entries.get(i).setPos(origin.add(4, 0, 0));
            }
            checkOrder(test, section, entries, area);
            for (int i = 159; i >= 80; i--) {
                section.remove(entries.remove(i));
            }
            checkOrder(test, section, entries, area);
        }
        test.succeed();
    }

    private static void checkOrder(
            GameTestHelper test, EntitySection<Entity> section, List<Entity> entries, AABB area) {
        for (var box : List.of(area, area.move(4, 0, 0))) {
            var expected =
                    entries.stream().filter(e -> e.getBoundingBox().intersects(box)).toList();
            test.assertValueEqual(collect(section, box), expected, "Storage order after movement");
        }
    }

    @GameTest
    public void rejoinAfterCrossingSectionBoundary(GameTestHelper test) {
        try (var fixture = ExplosionFixture.atSectionBoundary(test)) {
            fillStack(fixture);
            var moving = fixture.spawn(fixture.charge(0, 0, 0));
            var area = new TntBlastBox(moving.getBoundingBox());
            var across = new TntBlastBox(area.move(-4, 0, 0));
            var level = test.getLevel();
            var original = level.getEntities((Entity) null, area);
            test.assertValueEqual(original.size(), TntStack.MIN_SIZE + 1, "Initial stack");
            var origin = moving.position();
            moving.setPos(origin.add(-4, 0, 0));
            checkTargets(test, across, moving);
            test.assertValueEqual(
                    level.getEntities((Entity) null, area),
                    original.subList(0, TntStack.MIN_SIZE),
                    "Left section");
            moving.setPos(origin);
            checkTargets(test, across);
            test.assertValueEqual(
                    level.getEntities((Entity) null, area), original, "Reinserted once");
        }
        test.succeed();
    }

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
    public void preserveValidTargetsBesideNaNBox(GameTestHelper test) {
        try (var fixture = ExplosionFixture.inAir(test)) {
            for (int i = 1; i < TntStack.MIN_SIZE; i++) {
                fixture.spawn(fixture.charge(0, 0, 0));
            }
            var invalid = fixture.spawn(fixture.charge(0, 0, 0));
            var box = invalid.getBoundingBox();
            invalid.setBoundingBox(box.move(Double.NaN, 0, 0));

            var level = test.getLevel();
            var expected = level.getEntities((Entity) null, box);
            var actual = level.getEntities((Entity) null, new TntBlastBox(box));
            test.assertValueEqual(
                    expected.size(), TntStack.MIN_SIZE - 1, "Only the NaN box misses");
            test.assertValueEqual(actual.size(), expected.size(), "Keep every valid TNT hit");
            test.assertValueEqual(actual, expected, "Preserve hit order beside a NaN box");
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
