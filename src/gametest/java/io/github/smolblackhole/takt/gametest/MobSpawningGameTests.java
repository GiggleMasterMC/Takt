package io.github.smolblackhole.takt.gametest;

import java.lang.reflect.Method;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData;
import net.minecraft.world.level.chunk.ChunkGenerator;

public final class MobSpawningGameTests {
    private static final long FIRST_SEED = 61_447L;
    private static final int SEED_COUNT = 64;
    private static final long BELOW_CUTOFF_SEED = 20_233_775L;
    private static final long AT_CUTOFF_SEED = 3_063_180L;
    private static final float RIVER_CUTOFF = 0.98F;

    @GameTest
    public void skipsUnusedBiomeLookupWithoutChangingSeededSpawnChoices(GameTestHelper helper)
            throws ReflectiveOperationException {
        checkWeightedChoices(spawnsAt(helper, MobCategory.CREATURE));
        helper.succeed();
    }

    @GameTest
    public void oceanWaterSpawnsGoStraightToTheWeightedList(GameTestHelper helper)
            throws ReflectiveOperationException {
        helper.setBiome(Biomes.OCEAN);
        var ocean = spawnsAt(helper, MobCategory.WATER_AMBIENT);
        helper.assertFalse(ocean.reducesWaterSpawns(), "Ocean must skip the river roll");
        checkWeightedChoices(ocean);
        helper.succeed();
    }

    @GameTest
    public void riverWaterSpawnsDrawBeforeChoosingFish(GameTestHelper helper)
            throws ReflectiveOperationException {
        helper.setBiome(Biomes.RIVER);
        var river = spawnsAt(helper, MobCategory.WATER_AMBIENT);
        helper.assertTrue(river.reducesWaterSpawns(), "River must reduce water ambient spawns");

        var rejected = RandomSource.create(BELOW_CUTOFF_SEED);
        helper.assertValueEqual(
                rejected.nextFloat(), Math.nextDown(RIVER_CUTOFF), "Just below cutoff");
        river.checkSelection(BELOW_CUTOFF_SEED, Optional.empty(), rejected.nextLong());

        var accepted = RandomSource.create(AT_CUTOFF_SEED);
        helper.assertValueEqual(accepted.nextFloat(), RIVER_CUTOFF, "At cutoff");
        var expected = river.choices().getRandom(accepted);
        river.checkSelection(AT_CUTOFF_SEED, expected, accepted.nextLong());
        helper.succeed();
    }

    private static void checkWeightedChoices(SpawnTable table) throws ReflectiveOperationException {
        for (long seed = FIRST_SEED; seed < FIRST_SEED + SEED_COUNT; seed++) {
            var reference = RandomSource.create(seed);
            var expected = table.choices().getRandom(reference);
            table.checkSelection(seed, expected, reference.nextLong());
        }
    }

    private static SpawnTable spawnsAt(GameTestHelper helper, MobCategory category)
            throws NoSuchMethodException {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var generator = level.getChunkSource().getGenerator();
        var choices = generator.getMobsAt(level, level.structureManager(), category, pos);
        helper.assertFalse(choices.isEmpty(), "Missing spawns for " + category);
        return new SpawnTable(helper, category, pos, choices, randomSpawnSelector());
    }

    private record SpawnTable(
            GameTestHelper test,
            MobCategory category,
            BlockPos pos,
            WeightedList<SpawnerData> choices,
            Method selector) {
        boolean reducesWaterSpawns() {
            return test.getLevel().getBiome(pos).is(BiomeTags.REDUCED_WATER_AMBIENT_SPAWNS);
        }

        void checkSelection(long seed, Optional<SpawnerData> expected, long nextDraw)
                throws ReflectiveOperationException {
            var level = test.getLevel();
            var random = RandomSource.create(seed);
            var actual =
                    selector.invoke(
                            null,
                            level,
                            level.structureManager(),
                            level.getChunkSource().getGenerator(),
                            category,
                            random,
                            pos);
            String scenario = category + " seed " + seed;
            test.assertValueEqual(actual, expected, "Spawn entry for " + scenario);
            test.assertValueEqual(random.nextLong(), nextDraw, "Next RNG draw for " + scenario);
        }
    }

    private static Method randomSpawnSelector() throws NoSuchMethodException {
        var selector =
                NaturalSpawner.class.getDeclaredMethod(
                        "getRandomSpawnMobAt",
                        ServerLevel.class,
                        StructureManager.class,
                        ChunkGenerator.class,
                        MobCategory.class,
                        RandomSource.class,
                        BlockPos.class);
        selector.setAccessible(true);
        return selector;
    }
}
