package io.github.smolblackhole.takt.gametest;

import java.lang.reflect.Method;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData;
import net.minecraft.world.level.chunk.ChunkGenerator;

public final class MobSpawningGameTests {
    private static final long FIRST_SEED = 61_447L;
    private static final int SEED_COUNT = 64;
    private static final MobCategory CATEGORY = MobCategory.CREATURE;

    @GameTest
    public void skipsUnusedBiomeLookupWithoutChangingSeededSpawnChoices(GameTestHelper helper)
            throws ReflectiveOperationException {
        var level = helper.getLevel();
        var generator = level.getChunkSource().getGenerator();
        var position = helper.absolutePos(new BlockPos(2, 2, 2));
        var biomeSpawns = generator.getMobsAt(level, level.structureManager(), CATEGORY, position);
        helper.assertFalse(biomeSpawns.isEmpty(), "The test biome must have creature spawns");

        var selector = randomSpawnSelector();
        for (long seed = FIRST_SEED; seed < FIRST_SEED + SEED_COUNT; seed++) {
            var expected = biomeSpawns.getRandom(RandomSource.create(seed));
            var actual = invokeSelector(level, generator, selector, position, seed);
            helper.assertValueEqual(
                    actual.map(SpawnerData::type),
                    expected.map(SpawnerData::type),
                    "Takt must preserve the seeded creature choice for seed " + seed);
        }
        helper.succeed();
    }

    private static Optional<SpawnerData> invokeSelector(
            ServerLevel level,
            ChunkGenerator generator,
            Method selector,
            BlockPos position,
            long seed)
            throws ReflectiveOperationException {
        @SuppressWarnings("unchecked")
        var selected =
                (Optional<SpawnerData>)
                        selector.invoke(
                                null,
                                level,
                                level.structureManager(),
                                generator,
                                CATEGORY,
                                RandomSource.create(seed),
                                position);
        return selected;
    }

    private static Method randomSpawnSelector() throws NoSuchMethodException {
        var selector =
                NaturalSpawner.class.getDeclaredMethod(
                        "getRandomSpawnMobAt",
                        ServerLevel.class,
                        net.minecraft.world.level.StructureManager.class,
                        ChunkGenerator.class,
                        MobCategory.class,
                        RandomSource.class,
                        BlockPos.class);
        selector.setAccessible(true);
        return selector;
    }
}
