package io.github.smolblackhole.takt.gametest.fixtures;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public final class ExplosionFixture implements AutoCloseable {
    private final ServerLevel level;
    private final BlockPos origin;
    private final Map<BlockPos, BlockState> originals = new HashMap<>();
    private final List<Entity> targets = new ArrayList<>();

    private ExplosionFixture(GameTestHelper helper, BlockPos origin) {
        this.level = helper.getLevel();
        this.origin = origin;
    }

    public static ExplosionFixture inAir(GameTestHelper helper) {
        var pos = helper.absolutePos(BlockPos.ZERO);
        return new ExplosionFixture(
                helper,
                new BlockPos(
                        (pos.getX() & ~15) + 8, (pos.getY() & ~15) + 72, (pos.getZ() & ~15) + 8));
    }

    public static ExplosionFixture atSectionBoundary(GameTestHelper helper) {
        var pos = helper.absolutePos(BlockPos.ZERO);
        return new ExplosionFixture(
                helper,
                new BlockPos(pos.getX() & ~15, (pos.getY() & ~15) + 72, (pos.getZ() & ~15) + 8));
    }

    public BlockPos origin() {
        return origin;
    }

    public void set(BlockPos pos, Block block) {
        originals.computeIfAbsent(pos.immutable(), level::getBlockState);
        level.setBlockAndUpdate(pos, block.defaultBlockState());
    }

    public PrimedTnt charge(double x, double y, double z) {
        var pos = Vec3.atCenterOf(origin).add(x, y, z);
        var tnt = new PrimedTnt(level, pos.x, pos.y, pos.z, null);
        tnt.setDeltaMovement(Vec3.ZERO);
        return tnt;
    }

    public <T extends Entity> T spawn(T target) {
        if (!level.addFreshEntity(target)) {
            throw new IllegalStateException("Could not spawn " + target.getType());
        }
        targets.add(target);
        return target;
    }

    public void explode(PrimedTnt source, Explosion.BlockInteraction interaction) {
        new ServerExplosion(level, source, null, null, source.position(), 4, false, interaction)
                .explode();
    }

    @Override
    public void close() {
        targets.forEach(Entity::discard);
        originals.forEach(level::setBlockAndUpdate);
    }
}
