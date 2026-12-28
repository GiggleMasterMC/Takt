package io.github.smolblackhole.takt.features.environmentscan;

import io.github.smolblackhole.takt.features.environmentscan.mixins.CombiningPredicateAccessor;
import io.github.smolblackhole.takt.features.environmentscan.mixins.StateTestingPredicateAccessor;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.BlockGetter;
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

        // Only the first two predicates stay in this column. Keep region checks for other offsets
        BlockGetter column = level;
        if (level instanceof WorldGenRegion region && region.isWithinWriteZone(start)) {
            column =
                    region.getChunk(
                            SectionPos.blockToSectionCoord(start.getX()),
                            SectionPos.blockToSectionCoord(start.getZ()));
        }
        var cursor = start.mutable();
        var state = column.getBlockState(cursor);
        boolean matchesHere = here.takt$matches(state);
        BlockState rejectedAhead = null;
        for (int step = 0; ; step++) {
            // The final target may inspect one block beyond the search range
            cursor.move(direction);
            boolean last = step >= scan.maxSteps() || level.isOutsideBuildHeight(cursor.getY());
            if (last && !matchesHere) {
                return true;
            }
            var ahead = column.getBlockState(cursor);
            if (matchesHere && ahead != rejectedAhead) {
                if (next.takt$matches(ahead)) {
                    cursor.move(direction.getOpposite());
                    if (matchesRest(tests, level, cursor)) {
                        output.accept(cursor);
                        return true;
                    }
                    cursor.move(direction);
                } else {
                    rejectedAhead = ahead;
                }
            }
            if (last) {
                return true;
            }
            if (ahead != state) {
                state = ahead;
                matchesHere = here.takt$matches(state);
            }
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
