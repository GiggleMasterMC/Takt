package taktbench.entities;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import taktbench.Probe;
import taktbench.Scenario;

/** Retry a ground search as its target loads, a bridge is blocked and the route opens */
@Probe(value = "path", replay = true)
public final class PathScenario implements Scenario {
    private static final BlockPos START = new BlockPos(3000, 160, -3000);
    private static final int WALL = 30;
    private static final int DISTANCE = 56;
    private static final int SHIFTS = 4;
    private long missing;
    private long partial;
    private long reached;
    private long nodes;
    private long routeHash;

    @Override
    public boolean tick(MinecraftServer server, int tick) {
        var level = server.overworld();
        var target = START.east(DISTANCE);
        if (tick == 1) {
            checkMissingChunk(level, target);
            for (int x = START.getX() >> 4; x <= target.east(SHIFTS - 1).getX() >> 4; x++) {
                level.setChunkForced(x, START.getZ() >> 4, true);
            }
            return false;
        }
        for (int i = 0; i < DISTANCE + SHIFTS; i++) {
            if (!level.isPositionEntityTicking(START.east(i))) return false;
        }
        var navigation = cowNavigation(level, START);
        setWall(level, true);

        search(navigation, START, target, WALL - 1);
        var atWall = START.east(WALL - 1);
        var blocked = cowNavigation(level, atWall);
        for (int attempt = 0; attempt < 2; attempt++) {
            search(blocked, atWall, target, 0);
        }
        setWall(level, false);
        search(blocked, atWall, target, DISTANCE - WALL + 1);
        var route = search(navigation, START, target, DISTANCE);
        if (!navigation.moveTo(route, 1.0) || navigation.createPath(target, 0) != route) {
            throw new IllegalStateException("Navigation did not reuse the unfinished route");
        }

        for (int shift = 0; shift < SHIFTS; shift++) {
            var start = START.east(shift);
            var shifted = cowNavigation(level, start);
            for (int step = 0; step < SHIFTS; step++) {
                search(shifted, start, target.east(step), DISTANCE + step - shift);
            }
        }
        return true;
    }

    private void checkMissingChunk(ServerLevel level, BlockPos target) {
        buildBridge(level, 0, WALL - 1);
        var navigation = cowNavigation(level, START);
        var snapshot = new PathNavigationRegion(level, target.below(), target);
        var readBeforeLoad = new PathNavigationRegion(level, target.below(), target);
        if (!readBeforeLoad.getBlockState(target.below()).isAir()) {
            throw new IllegalStateException("Expected air in the missing chunk");
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            if (navigation.createPath(target, 0) != null
                    || level.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4)
                            != null) {
                throw new IllegalStateException(
                        "Navigation must leave the missing target chunk unloaded");
            }
            missing++;
        }

        buildBridge(level, WALL, DISTANCE + SHIFTS - 1);
        var loaded = new PathNavigationRegion(level, target.below(), target);
        if (!snapshot.getBlockState(target.below()).isAir()
                || !readBeforeLoad.getBlockState(target.below()).isAir()
                || !loaded.getBlockState(target.below()).is(Blocks.STONE)) {
            throw new IllegalStateException(
                    "Path regions must preserve chunk availability at construction");
        }
    }

    private static PathNavigation cowNavigation(ServerLevel level, BlockPos start) {
        var cow = EntityTypes.COW.create(level, EntitySpawnReason.COMMAND);
        if (cow == null) {
            throw new IllegalStateException("Failed to create a pathfinding cow");
        }
        cow.snapTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 0, 0);
        cow.setOnGround(true);
        cow.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(64);
        return cow.getNavigation();
    }

    private static void buildBridge(ServerLevel level, int from, int through) {
        for (int offset = from; offset <= through; offset++) {
            level.setBlock(START.east(offset).below(), Blocks.STONE.defaultBlockState(), 3);
        }
    }

    private static void setWall(ServerLevel level, boolean closed) {
        var state = (closed ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        for (int height = 0; height < 3; height++) {
            level.setBlock(START.east(WALL).above(height), state, 3);
        }
    }

    private Path search(PathNavigation navigation, BlockPos start, BlockPos target, int steps) {
        var path = navigation.createPath(target, 0);
        boolean reachable = start.east(steps).equals(target);
        if (path == null
                || path.canReach() != reachable
                || !path.getTarget().equals(target)
                || path.getNodeCount() != steps + 1) {
            throw new IllegalStateException(
                    "Expected "
                            + (steps + 1)
                            + " nodes from "
                            + start
                            + " towards "
                            + target
                            + ", got "
                            + path);
        }
        if (reachable) {
            reached++;
        } else {
            partial++;
        }
        for (int i = 0; i < path.getNodeCount(); i++) {
            var node = path.getNode(i);
            if (!node.asBlockPos().equals(start.east(i))) {
                throw new IllegalStateException("Unexpected bridge node " + i + " at " + node);
            }
            nodes++;
            routeHash = 31 * routeHash + node.asBlockPos().asLong();
            routeHash = 31 * routeHash + node.type.ordinal();
            routeHash = 31 * routeHash + Float.floatToIntBits(node.costMalus);
        }
        return path;
    }

    @Override
    public Map<String, Long> result() {
        return Map.of(
                "missing",
                missing,
                "partial",
                partial,
                "reached",
                reached,
                "nodes",
                nodes,
                "routeHash",
                routeHash);
    }
}
