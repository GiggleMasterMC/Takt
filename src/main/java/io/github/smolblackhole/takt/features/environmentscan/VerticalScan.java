package io.github.smolblackhole.takt.features.environmentscan;

import io.github.smolblackhole.takt.features.environmentscan.mixins.CombiningPredicateAccessor;
import io.github.smolblackhole.takt.features.environmentscan.mixins.StateTestingPredicateAccessor;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.AllOfPredicate;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import net.minecraft.world.level.levelgen.blockpredicates.MatchingBlocksPredicate;
import net.minecraft.world.level.levelgen.placement.EnvironmentScanPlacement;

public final class VerticalScan {
    private VerticalScan() {}

    public static boolean tryPlace(
            EnvironmentScanPlacement scan,
            WorldGenLevel level,
            BlockPos start,
            Consumer<BlockPos> output) {
        var direction = scan.directionOfSearch();
        if (direction.getAxis() != Direction.Axis.Y
                || scan.allowedSearchCondition() != BlockPredicate.alwaysTrue()
                || scan.targetCondition().getClass() != AllOfPredicate.class) {
            return false;
        }
        var tests = ((CombiningPredicateAccessor) scan.targetCondition()).takt$predicates();
        if (tests.size() < 2) {
            return false;
        }
        for (var test : tests) {
            if (test.getClass() != MatchingBlocksPredicate.class) {
                return false;
            }
        }
        var here = (StateTestingPredicateAccessor) tests.get(0);
        var next = (StateTestingPredicateAccessor) tests.get(1);
        if (!here.takt$offset().equals(Vec3i.ZERO)
                || !next.takt$offset().equals(direction.getUnitVec3i())) {
            return false;
        }

        var cursor = start.mutable();
        var state = level.getBlockState(cursor);
        for (int step = 0; ; step++) {
            BlockState ahead = null;
            if (here.takt$matches(state)) {
                ahead = level.getBlockState(cursor.move(direction));
                cursor.move(direction.getOpposite());
                if (next.takt$matches(ahead) && matchesRest(tests, level, cursor)) {
                    output.accept(cursor);
                    return true;
                }
            }
            // Minecraft tests the target once more after the last move
            if (step >= scan.maxSteps()
                    || level.isOutsideBuildHeight(cursor.move(direction).getY())) {
                return true;
            }
            state = ahead != null ? ahead : level.getBlockState(cursor);
        }
    }

    private static boolean matchesRest(
            List<BlockPredicate> tests, WorldGenLevel level, BlockPos cursor) {
        for (int i = 2; i < tests.size(); i++) {
            if (!tests.get(i).test(level, cursor)) {
                return false;
            }
        }
        return true;
    }
}
