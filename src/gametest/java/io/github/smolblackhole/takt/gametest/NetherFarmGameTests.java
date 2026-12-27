package io.github.smolblackhole.takt.gametest;

import com.mojang.authlib.GameProfile;
import io.github.smolblackhole.takt.rules.netherfarm.FarmSettings;
import io.github.smolblackhole.takt.rules.netherfarm.FarmSpawns;
import java.util.List;
import java.util.OptionalInt;
import java.util.Properties;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

public final class NetherFarmGameTests {
    @GameTest(maxTicks = 40)
    public void retryMissingRoofAndKeepResolvedHeight(GameTestHelper helper) {
        var level = helper.getLevel().getServer().getLevel(Level.NETHER);
        var roof = new BlockPos(16384, level.getMaxY() - 12, 16384);
        var below = roof.below();
        var station =
                new FarmSettings.Station(
                        "minecraft:the_nether", roof.getX(), roof.getZ(), OptionalInt.empty(), 0);
        var settings = new FarmSettings(List.of(station));
        var farm = new FarmSpawns(settings, Level.NETHER);
        var farmer = helper.makeMockPlayer(GameType.SURVIVAL);
        farmer.setPos(roof.getX() + 0.5, roof.getY() + 4, roof.getZ() + 0.5);
        int cx = roof.getX() >> 4;
        int cz = roof.getZ() >> 4;
        var chunks = level.getChunkSource();
        helper.assertTrue(chunks.getChunkNow(cx, cz) == null, "Missing center chunk");
        helper.assertFalse(
                farm.blocks(level, below, farmer, 25, List.of()), "Missing roof allows spawns");
        helper.assertTrue(
                chunks.getChunkNow(cx, cz) == null, "Roof scan did not request the chunk");
        for (int tick : new int[] {19, 20}) {
            helper.runAfterDelay(
                    tick,
                    () -> {
                        var previous = level.getBlockState(roof);
                        helper.assertTrue(previous.isAir(), "Free space above the Nether ceiling");
                        try {
                            level.setBlockAndUpdate(roof, Blocks.BEDROCK.defaultBlockState());
                            helper.assertValueEqual(
                                    farm.blocks(level, below, farmer, 25, List.of()),
                                    tick == 20,
                                    "Roof retry at tick " + tick);
                            helper.assertFalse(
                                    farm.blocks(level, roof, farmer, 16, List.of()),
                                    "Roof itself stays eligible");
                        } finally {
                            level.setBlockAndUpdate(roof, previous);
                        }
                    });
        }
        helper.runAfterDelay(
                21,
                () -> {
                    helper.assertTrue(
                            farm.blocks(level, below, farmer, 25, List.of()),
                            "Keep the resolved height");
                    var fresh = new FarmSpawns(settings, Level.NETHER);
                    helper.assertFalse(
                            fresh.blocks(level, below, farmer, 25, List.of()),
                            "New level rescans the column");
                    helper.succeed();
                });
    }

    @GameTest
    public void farmerCrossesStationEdgeAboveTheRoof(GameTestHelper helper) {
        var farm =
                new FarmSpawns(
                        new FarmSettings(List.of(station(Level.NETHER, -484, -271, 191))),
                        Level.NETHER);
        var farmer = helper.makeMockPlayer(GameType.SURVIVAL);
        var below = new BlockPos(-484, 190, -271);
        var roof = below.above();
        farmer.setPos(-500, 243, -271);
        helper.assertTrue(
                blocksAt(helper, farm, farmer, below), "Station includes the western edge");
        helper.assertFalse(
                blocksAt(helper, farm, farmer, roof), "Spawns at roof height stay eligible");

        farmer.setPos(-468, 243, -255);
        helper.assertTrue(
                blocksAt(helper, farm, farmer, below), "Station includes the opposite corner");
        farmer.setPos(-468, 243, -254.99);
        helper.assertFalse(blocksAt(helper, farm, farmer, below), "Outside the Z boundary");
        farmer.setPos(-500.01, 243, -271);
        helper.assertFalse(
                blocksAt(helper, farm, farmer, below),
                "Leaving the station restores spawns below the roof");
        farmer.setPos(-484, 191, -271);
        helper.assertFalse(
                blocksAt(helper, farm, farmer, below), "The farmer must be above the roof");
        helper.succeed();
    }

    private static FarmSettings.Station station(
            net.minecraft.resources.ResourceKey<Level> dimension, int x, int z, int y) {
        return new FarmSettings.Station(
                dimension.identifier().toString(), x, z, OptionalInt.of(y), 0);
    }

    @GameTest
    public void reducesSpawnsWithoutClosingTheArea(GameTestHelper helper) {
        var station =
                new FarmSettings.Station("minecraft:the_nether", 0, 0, OptionalInt.of(191), 5);
        var farm = new FarmSpawns(new FarmSettings(List.of(station)), Level.NETHER);
        var farmer = helper.makeMockPlayer(GameType.SURVIVAL);
        farmer.setPos(0, 243, 0);
        var below = new BlockPos(0, 180, 0);
        int allowed = 0;
        for (int i = 0; i < 10_000; ++i) {
            if (!farm.blocks(helper.getLevel(), below, farmer, 63 * 63, List.of())) {
                ++allowed;
            }
        }
        helper.assertTrue(
                allowed > 350 && allowed < 650, "Expected about 5% of attempts, got " + allowed);
        helper.succeed();
    }

    @GameTest
    public void selectsStationsByDimensionAndHeight(GameTestHelper helper) {
        var settings =
                new FarmSettings(
                        List.of(
                                station(Level.NETHER, 0, 0, 191),
                                station(Level.OVERWORLD, 0, 0, 64),
                                station(Level.OVERWORLD, 48, 0, 100)));
        var farms = new FarmSpawns(settings, Level.OVERWORLD);
        var farmer = helper.makeMockPlayer(GameType.SURVIVAL);
        var pos = new BlockPos(0, 80, 0);
        farmer.setPos(0, 120, 0);
        helper.assertFalse(
                farms.blocks(helper.getLevel(), pos, farmer, 1600, List.of()),
                "Ignore the Nether station at the same coordinates");
        farmer.setPos(48, 120, 0);
        helper.assertTrue(
                farms.blocks(helper.getLevel(), pos, farmer, 3904, List.of()),
                "The second station covers this spawn");
        helper.succeed();
    }

    private static boolean blocksAt(
            GameTestHelper test, FarmSpawns farm, Player farmer, BlockPos pos) {
        double distance = farmer.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        return farm.blocks(test.getLevel(), pos, farmer, distance, List.of());
    }

    @GameTest
    public void protectsOnlyTheFarmersSpawnArea(GameTestHelper helper) {
        var settings = new FarmSettings(List.of(station(Level.NETHER, 0, 0, 191)));
        var level = helper.getLevel().getServer().getLevel(Level.NETHER);
        boolean enabled = Boolean.getBoolean("takt.test.optIns");
        helper.assertValueEqual(
                level instanceof FarmSpawns.Source, enabled, "Farm rule attached to level");
        var farm =
                enabled
                        ? ((FarmSpawns.Source) level).takt$farmSpawns()
                        : new FarmSpawns(settings, Level.NETHER);
        var farmer = helper.makeMockPlayer(GameType.SURVIVAL);
        farmer.setPos(0.5, 243, 0.5);
        var below = new BlockPos(0, 180, 0);
        var above = new BlockPos(30, 244, 0);
        helper.assertTrue(farm.blocks(level, below, farmer, 63 * 63, List.of()), "Below the roof");
        helper.assertFalse(farm.blocks(level, above, farmer, 901, List.of()), "On a platform");
        helper.assertFalse(farm.blocks(level, below, farmer, 129 * 129, List.of()), "Out of range");
        helper.assertTrue(
                farm.blocks(level, below, farmer, 128 * 128, List.of()),
                "Include the exact spawn radius");
        helper.assertFalse(
                new FarmSpawns(settings, Level.OVERWORLD)
                        .blocks(helper.getLevel(), below, farmer, 63 * 63, List.of()),
                "Keep Overworld spawns");
        helper.assertFalse(
                new FarmSpawns(settings, Level.END)
                        .blocks(helper.getLevel(), below, farmer, 63 * 63, List.of()),
                "Keep End spawns");

        var visitor =
                new ServerPlayer(
                        level.getServer(),
                        level,
                        new GameProfile(UUID.randomUUID(), "Visitor"),
                        ClientInformation.createDefault());
        visitor.setPos(80.5, 180, 0.5);
        helper.assertFalse(
                farm.blocks(level, below, farmer, 63 * 63, List.of(visitor)),
                "Another player is in range");
        visitor.setPos(128.5, 180, 0.5);
        helper.assertFalse(
                farm.blocks(level, below, farmer, 63 * 63, List.of(visitor)),
                "Protect a visitor at the exact spawn radius");
        visitor.setPos(129.5, 180, 0.5);
        helper.assertTrue(
                farm.blocks(level, below, farmer, 63 * 63, List.of(visitor)),
                "Visitor is outside the spawn radius");
        farmer.setPos(20.5, 243, 0.5);
        helper.assertFalse(
                farm.blocks(level, below, farmer, 4369, List.of()), "Farmer left the station");
        helper.succeed();
    }

    @GameTest
    public void rejectsInvalidFarmSettings(GameTestHelper helper) {
        var settings = new Properties();
        assertInvalid(helper, settings, "missing dimension");
        settings.setProperty("dimension", "invalid id");
        assertInvalid(helper, settings, "invalid dimension");
        settings.setProperty("dimension", "minecraft:the_nether");
        settings.setProperty("centerX", "0");
        settings.setProperty("centerZ", "0");
        assertInvalid(helper, settings, "missing roofY");
        settings.setProperty("roofY", "bad");
        assertInvalid(helper, settings, "invalid roofY");
        settings.setProperty("belowRoofPercent", "5");
        settings.setProperty("roofY", "-3000");
        assertInvalid(helper, settings, "roofY outside build height");
        settings.setProperty("roofY", "3000");
        assertInvalid(helper, settings, "roofY outside build height");
        settings.setProperty("roofY", "191");
        settings.setProperty("belowRoofPercent", "five");
        assertInvalid(helper, settings, "invalid belowRoofPercent");
        settings.remove("belowRoofPercent");
        assertInvalid(helper, settings, "missing belowRoofPercent");
        settings.setProperty("belowRoofPercent", "101");
        assertInvalid(helper, settings, "belowRoofPercent outside 0..100");
        settings.setProperty("belowRoofPercent", "0");
        settings.setProperty("centerX", "29999985");
        assertInvalid(helper, settings, "centerX outside station bounds");
        settings.setProperty("centerX", "29999984");
        settings.setProperty("centerZ", "-2147483648");
        assertInvalid(helper, settings, "centerZ outside station bounds");
        settings.setProperty("centerZ", "-29999984");
        helper.assertValueEqual(
                FarmSettings.parse(settings),
                station(Level.NETHER, 29999984, -29999984, 191),
                "Station fits at the world limits");
        helper.succeed();
    }

    private static void assertInvalid(GameTestHelper helper, Properties settings, String reason) {
        try {
            FarmSettings.parse(settings);
        } catch (IllegalArgumentException failure) {
            helper.assertValueEqual(failure.getMessage(), reason, "Invalid farm settings");
            return;
        }
        helper.fail("Accepted invalid settings: " + reason);
    }
}
