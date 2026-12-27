package taktbench.pistons;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.phys.Vec3;
import taktbench.Probe;
import taktbench.Scenario;

/** Compare the ordered movements of a free stack and a stack backed against a wall */
@Probe(value = "pistons", replay = true)
public final class PistonScenario implements Scenario {
    private static final int STACK = 3000;
    private static final int ITEMS = 64;
    private static final BlockPos FREE = new BlockPos(8, 160, 8);
    private static final BlockPos WALL = FREE.south(16);
    private final Map<Entity, Integer> ids = new IdentityHashMap<>();
    private final int[] moves = new int[STACK * 2];
    private long freeHash, wallHash;
    private int start;
    private static PistonScenario active;

    @Override
    public boolean tick(MinecraftServer server, int tick) {
        var level = server.overworld();
        if (tick == 1) {
            level.setChunkForced(0, 0, true);
            level.setChunkForced(0, 1, true);
            return false;
        }
        if (start == 0) {
            if (!level.isPositionEntityTicking(FREE) || !level.isPositionEntityTicking(WALL))
                return false;
            start = tick;
            setup(level, FREE);
            level.setBlockAndUpdate(WALL.east(), Blocks.OBSIDIAN.defaultBlockState());
            setup(level, WALL);
            active = this;
            return false;
        }
        if (tick - start < 5) return false;
        active = null;
        ids.forEach(
                (entity, id) -> {
                    boolean blocked = id >= STACK;
                    boolean displaced = entity.getX() > 9;
                    if (moves[id] != 2
                            || entity.isRemoved()
                            || displaced == blocked
                            || blocked && entity.getBoundingBox().maxX > 9.000001) {
                        throw new IllegalStateException(
                                "TNT "
                                        + id
                                        + " moved "
                                        + moves[id]
                                        + " times to "
                                        + entity.position());
                    }
                });
        return true;
    }

    private void setup(ServerLevel level, BlockPos pos) {
        var piston =
                Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST);
        level.setBlockAndUpdate(pos.west(), piston);
        for (int i = 0; i < ITEMS; i++) {
            var item =
                    new ItemEntity(
                            level,
                            pos.getX() + 3.5,
                            pos.getY(),
                            pos.getZ() + 0.5,
                            new ItemStack(Items.STONE, 64),
                            0,
                            0,
                            0);
            item.setNoGravity(true);
            if (!level.addFreshEntity(item)) throw new IllegalStateException("Missing item stack");
        }
        for (int i = 0; i < STACK; i++) {
            var tnt = new PrimedTnt(EntityTypes.TNT, level);
            tnt.setPos(pos.getX() + 0.49, pos.getY(), pos.getZ() + 0.5);
            tnt.setNoGravity(true);
            tnt.setFuse(Short.MAX_VALUE);
            if (!level.addFreshEntity(tnt)) throw new IllegalStateException("Missing TNT");
            ids.put(tnt, ids.size());
        }
        level.setBlockAndUpdate(pos.west(2), Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    public static void moved(Entity entity) {
        if (active != null) active.record(entity);
    }

    private void record(Entity entity) {
        int id = ids.get(entity);
        moves[id]++;
        long hash = 31 * (id < STACK ? freeHash : wallHash) + id;
        hash = vector(vector(hash, entity.position()), entity.getDeltaMovement());
        hash = 31 * hash + entity.getRemainingFireTicks();
        hash = 31 * hash + Double.doubleToRawLongBits(entity.fallDistance);
        hash =
                31 * hash
                        + (entity.onGround() ? 1 : 0)
                        + (entity.horizontalCollision ? 2 : 0)
                        + (entity.verticalCollision ? 4 : 0);
        if (id < STACK) freeHash = hash;
        else wallHash = hash;
    }

    private static long vector(long hash, Vec3 v) {
        hash = 31 * hash + Double.doubleToRawLongBits(v.x);
        hash = 31 * hash + Double.doubleToRawLongBits(v.y);
        return 31 * hash + Double.doubleToRawLongBits(v.z);
    }

    @Override
    public Map<String, Long> result() {
        return Map.of("pushes", 2L * ids.size(), "free", freeHash, "wall", wallHash);
    }
}
