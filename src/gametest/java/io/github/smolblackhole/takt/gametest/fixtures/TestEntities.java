package io.github.smolblackhole.takt.gametest.fixtures;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public final class TestEntities implements AutoCloseable {
    private final GameTestHelper test;
    private final List<Entity> spawned = new ArrayList<>();

    public TestEntities(GameTestHelper test) {
        this.test = test;
    }

    static PrimedTnt stationaryTnt(ServerLevel level, Vec3 start) {
        var tnt = new PrimedTnt(level, start.x, start.y, start.z, null);
        tnt.setDeltaMovement(Vec3.ZERO);
        return tnt;
    }

    public PrimedTnt spawnTnt(BlockPos cell) {
        return spawn(stationaryTnt(test.getLevel(), Vec3.atBottomCenterOf(test.absolutePos(cell))));
    }

    public Boat spawnBoat(BlockPos cell) {
        return track(test.spawn(EntityTypes.OAK_BOAT, cell));
    }

    public ItemEntity dropNetherrack(BlockPos cell) {
        return track(test.spawnItem(Items.NETHERRACK, Vec3.atBottomCenterOf(cell)));
    }

    public <T extends Entity> T spawn(T entity) {
        if (!test.getLevel().addFreshEntity(entity)) {
            throw new IllegalStateException("Could not spawn " + entity.getType());
        }
        return track(entity);
    }

    private <T extends Entity> T track(T entity) {
        spawned.add(entity);
        return entity;
    }

    @Override
    public void close() {
        for (var entity : spawned) {
            if (!entity.isRemoved()) {
                entity.discard();
            }
        }
    }
}
