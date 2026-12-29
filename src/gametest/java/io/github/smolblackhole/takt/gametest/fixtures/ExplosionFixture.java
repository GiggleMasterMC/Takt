package io.github.smolblackhole.takt.gametest.fixtures;

import java.util.HashMap;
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
    private final TestEntities targets;

    private ExplosionFixture(GameTestHelper helper, BlockPos origin) {
        this.level = helper.getLevel();
        this.targets = new TestEntities(helper);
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
        var edge = new BlockPos(pos.getX() & ~15, (pos.getY() & ~15) + 72, (pos.getZ() & ~15) + 8);
        // A test on the west end of a batch can border a chunk outside the entity ticking area
        var level = helper.getLevel();
        if (!level.isPositionEntityTicking(edge.west())
                && level.isPositionEntityTicking(edge.east(16))) {
            edge = edge.east(16);
        }
        return new ExplosionFixture(helper, edge);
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
        return TestEntities.stationaryTnt(level, pos);
    }

    public <T extends Entity> T spawn(T target) {
        return targets.spawn(target);
    }

    public void explode(PrimedTnt source, Explosion.BlockInteraction interaction) {
        new ServerExplosion(level, source, null, null, source.position(), 4, false, interaction)
                .explode();
    }

    @Override
    public void close() {
        targets.close();
        originals.forEach(level::setBlockAndUpdate);
    }
}
