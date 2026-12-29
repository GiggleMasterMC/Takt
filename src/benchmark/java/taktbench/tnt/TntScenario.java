package taktbench.tnt;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import taktbench.Probe;
import taktbench.Scenario;

/** Two isolated charges in one tick. IDs describe spawn order, never the global entity counter */
@Probe(value = "tnt", replay = true)
public final class TntScenario implements Scenario {
    private static final int CHARGES = 2;
    private static final int TARGETS = 3;
    private static final int HIT_BYTES = 72;
    private static final int PUSH_BYTES = 64;
    private final ByteBuffer hits = ByteBuffer.allocate(CHARGES * TARGETS * HIT_BYTES);
    private final ByteBuffer pushes = ByteBuffer.allocate(CHARGES * TARGETS * PUSH_BYTES);
    private final Map<Entity, Integer> ids = new IdentityHashMap<>();
    private final ArrayList<Entity> pushed = new ArrayList<>();
    private int explosion;
    private int source;
    private Entity pending;
    private long successes, tntDamage, damage, blocks, world, stacks, items, drops, rng;
    public static TntScenario active;

    @Override
    public boolean tick(MinecraftServer server, int tick) throws IOException {
        var level = server.overworld();
        if (tick == 1) {
            for (int i = 0; i < CHARGES; i++) level.setChunkForced(2 * i, 0, true);
            return false;
        }
        for (int i = 0; i < CHARGES; i++) {
            if (!level.isPositionEntityTicking(new BlockPos(8 + 32 * i, 160, 8))) return false;
        }
        for (int i = 0; i < CHARGES; i++) {
            explosion = i + 1;
            blast(level, new BlockPos(8 + 32 * i, level.getMaxY() - 14, 8));
        }
        if (hits.position() != CHARGES * 2 * HIT_BYTES
                || pushes.position() != pushes.capacity()
                || successes != CHARGES * 2
                || tntDamage != 0
                || stacks == 0
                || blocks == 0
                || pending != null) {
            throw new IllegalStateException("Incomplete explosion trace: " + result());
        }
        write("hits", hits);
        write("pushes", pushes);
        return true;
    }

    private void blast(ServerLevel level, BlockPos center) {
        var origin = Vec3.atCenterOf(center);
        // Keep the entire blast inside an empty column above terrain
        level.getChunkAt(center);
        for (var pos : BlockPos.betweenClosed(center.offset(-6, -6, -6), center.offset(6, 6, 6))) {
            if (!level.getBlockState(pos).isAir())
                throw new IllegalStateException("Occupied blast site " + pos);
        }
        for (int x = -2; x <= 2; x++) {
            level.setBlock(
                    center.offset(x, 0, -1),
                    (x == 0 ? Blocks.DIRT : Blocks.NETHERRACK).defaultBlockState(),
                    2);
        }
        var charge = new PrimedTnt(EntityTypes.TNT, level);
        charge.setPos(origin);
        source = register(charge);
        spawn(level, new PrimedTnt(EntityTypes.TNT, level), origin.add(1, 0, 1));
        for (int dx : new int[] {-2, 2}) {
            var target = new IronGolem(EntityTypes.IRON_GOLEM, level);
            target.setNoAi(true);
            spawn(level, target, origin.add(dx, 0, 2));
        }
        level.getRandom().setSeed(187234L + explosion);
        active = this;
        try {
            pushed.clear();
            var blast =
                    new ServerExplosion(
                            level,
                            charge,
                            null,
                            null,
                            origin,
                            4.0F,
                            false,
                            Explosion.BlockInteraction.DESTROY);
            blast.explode();
            checkCarpetOutcome(blast);
            rng = 31 * rng + level.getRandom().nextLong();
        } finally {
            active = null;
        }
    }

    private void checkCarpetOutcome(ServerExplosion blast) {
        try {
            var field = ServerExplosion.class.getDeclaredField("affectedEntities");
            field.setAccessible(true);
            if (!pushed.equals(field.get(blast))) {
                throw new IllegalStateException(
                        "Carpet explosion outcome lost or reordered targets");
            }
        } catch (NoSuchFieldException absent) {
            // The field only exists with Carpet's explosion outcome mixin
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private int register(Entity entity) {
        int id = ids.size() + 1;
        ids.put(entity, id);
        return id;
    }

    private void spawn(ServerLevel level, Entity entity, Vec3 pos) {
        entity.setPos(pos);
        register(entity);
        if (!level.addFreshEntity(entity))
            throw new IllegalStateException("Could not add " + entity);
    }

    public void hit(Entity entity, float amount, boolean success) {
        if (entity instanceof PrimedTnt) {
            if (success) tntDamage++;
            return;
        }
        if (pending != null) throw new IllegalStateException("Hit without matching impulse");
        pending = entity;
        if (success) successes++;
        int bits = Float.floatToRawIntBits(amount);
        damage = 31 * damage + bits;
        hits.putLong(explosion).putLong(ids.get(entity)).putInt(bits).putInt(success ? 1 : 0);
    }

    public void push(Entity entity, Vec3 impulse) {
        pushed.add(entity);
        pushes.putInt(explosion).putInt(source).putInt(ids.get(entity)).putInt(0);
        motion(pushes, impulse, entity.getDeltaMovement());
        if (entity instanceof PrimedTnt) return;
        if (pending != entity) throw new IllegalStateException("Unexpected push target " + entity);
        motion(hits, impulse, entity.getDeltaMovement());
        pending = null;
    }

    public void block(BlockPos pos, BlockState before, BlockState after) {
        if (before == after) return;
        blocks++;
        world = 31 * world + pos.asLong();
        world = 31 * world + before.toString().hashCode();
        world = 31 * world + after.toString().hashCode();
    }

    public void drop(ItemEntity entity) {
        var stack = entity.getItem();
        stacks++;
        items += stack.getCount();
        drops = 31 * drops + BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().hashCode();
        drops = 31 * drops + stack.getCount();
        drops = 31 * drops + entity.blockPosition().asLong();
    }

    private static void motion(ByteBuffer output, Vec3 impulse, Vec3 velocity) {
        output.putDouble(impulse.x).putDouble(impulse.y).putDouble(impulse.z);
        output.putDouble(velocity.x).putDouble(velocity.y).putDouble(velocity.z);
    }

    private static void write(String name, ByteBuffer data) throws IOException {
        Files.write(
                Path.of("taktbench-" + name + ".bin"),
                Arrays.copyOf(data.array(), data.position()));
    }

    @Override
    public Map<String, Long> result() {
        return Map.ofEntries(
                Map.entry("explosions", (long) explosion),
                Map.entry("pushes", (long) pushes.position() / PUSH_BYTES),
                Map.entry("hits", (long) hits.position() / HIT_BYTES),
                Map.entry("success", successes),
                Map.entry("damage", damage),
                Map.entry("tntDmg", tntDamage),
                Map.entry("blocks", blocks),
                Map.entry("world", world),
                Map.entry("stacks", stacks),
                Map.entry("items", items),
                Map.entry("drops", drops),
                Map.entry("rng", rng));
    }
}
