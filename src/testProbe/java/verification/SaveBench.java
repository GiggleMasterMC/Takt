package verification;

import io.github.smolblackhole.takt.autosave.PlayerNbtWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.util.Util;

public final class SaveBench {

    private static final int PLAYERS = 12;
    private static final int WARMUP_ROUNDS = 8;
    private static final int ROUNDS = 40;

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[0]);
        Path snapshot = Path.of(args[1]);
        CompoundTag player = NbtIo.readCompressed(snapshot, NbtAccounter.unlimitedHeap());

        CompoundTag[] raw = new CompoundTag[PLAYERS];
        Arrays.setAll(raw, i -> player.copy());
        bench(root, "unmodified-player", raw);
        bench(root, "small", players(player, new int[PLAYERS]));
        bench(
                root,
                "mixed",
                players(
                        player,
                        new int[] {
                            0, 0, 0, 0, 1200, 2600, 5500, 8200, 12000, 18500, 32000, 65000
                        }));
        bench(
                root,
                "large",
                players(
                        player,
                        new int[] {
                            32000, 36000, 40000, 44000, 48000, 52000, 55000, 60000, 64000, 68000,
                            73000, 80000
                        }));
    }

    private static void bench(Path root, String scenario, CompoundTag[] fixtures)
            throws IOException {
        Path vanilla = Files.createDirectories(root.resolve(scenario + "-vanilla"));
        Path patched = Files.createDirectories(root.resolve(scenario + "-patched"));
        double[] baseMs = new double[ROUNDS];
        double[] patchMs = new double[ROUNDS];

        for (int round = -WARMUP_ROUNDS; round < ROUNDS; round++) {
            double base;
            double patch;
            if ((round & 1) == 0) {
                base = saveAll(vanilla, fixtures, round, NbtIo::writeCompressed);
                patch = saveAll(patched, fixtures, round, PlayerNbtWriter::write);
            } else {
                patch = saveAll(patched, fixtures, round, PlayerNbtWriter::write);
                base = saveAll(vanilla, fixtures, round, NbtIo::writeCompressed);
            }
            if (round >= 0) {
                baseMs[round] = base;
                patchMs[round] = patch;
            }
        }

        long min = Long.MAX_VALUE;
        long max = 0;
        for (int index = 0; index < PLAYERS; index++) {
            String name = "player-" + index;
            Path base = vanilla.resolve(name + ".dat");
            verifyFiles(fixtures[index], base, patched.resolve(name + ".dat"), ROUNDS - 1);
            verifyFiles(
                    fixtures[index],
                    vanilla.resolve(name + ".dat_old"),
                    patched.resolve(name + ".dat_old"),
                    ROUNDS - 2);
            min = Math.min(min, Files.size(base));
            max = Math.max(max, Files.size(base));
        }

        Arrays.sort(baseMs);
        Arrays.sort(patchMs);
        System.out.printf(
                Locale.ROOT,
                "%s | each %d-%d B compressed | %d batches of %d | vanilla p50 %.2f p95 %.2f ms | patch p50 %.2f p95 %.2f ms%n",
                scenario,
                min,
                max,
                ROUNDS,
                PLAYERS,
                percentile(baseMs, 0.5),
                percentile(baseMs, 0.95),
                percentile(patchMs, 0.5),
                percentile(patchMs, 0.95));
    }

    private static CompoundTag[] players(CompoundTag template, int[] payloadSizes) {
        var random = new Random(917310);
        var players = new CompoundTag[PLAYERS];
        for (int i = 0; i < PLAYERS; i++) {
            CompoundTag player = template.copy();
            ListTag items = new ListTag();
            byte[] moddedItemData = new byte[payloadSizes[i]];
            random.nextBytes(moddedItemData);
            for (byte slot = 0; slot < 36; slot++) {
                CompoundTag stack = new CompoundTag();
                stack.putByte("Slot", slot);
                stack.putString(
                        "id", slot % 2 == 0 ? "minecraft:stone" : "minecraft:diamond_pickaxe");
                stack.putInt("count", slot % 2 == 0 ? 64 : 1);
                CompoundTag itemData = new CompoundTag();
                itemData.putString(
                        "test-id", new UUID(random.nextLong(), random.nextLong()).toString());
                if (slot == 0 && moddedItemData.length > 0) {
                    itemData.putByteArray("test-payload", moddedItemData);
                }
                CompoundTag components = new CompoundTag();
                components.put("minecraft:custom_data", itemData);
                stack.put("components", components);
                items.add(stack);
            }
            player.put("Inventory", items);
            players[i] = player;
        }
        return players;
    }

    private static double saveAll(Path directory, CompoundTag[] players, int round, Save save)
            throws IOException {
        long start = System.nanoTime();
        for (int index = 0; index < players.length; index++) {
            String name = "player-" + index;
            Path temporary = Files.createTempFile(directory, name, ".dat");
            players[index].putInt("XpLevel", round);
            save.write(players[index], temporary);
            Util.safeReplaceFile(
                    directory.resolve(name + ".dat"),
                    temporary,
                    directory.resolve(name + ".dat_old"));
        }
        return (System.nanoTime() - start) / 1_000_000.0;
    }

    private static void verifyFiles(CompoundTag fixture, Path vanilla, Path patched, int round)
            throws IOException {
        fixture.putInt("XpLevel", round);
        if (Files.mismatch(vanilla, patched) != -1
                || !fixture.equals(NbtIo.readCompressed(patched, NbtAccounter.unlimitedHeap()))) {
            throw new AssertionError("Player save changed bytes or NBT values: " + patched);
        }
    }

    private static double percentile(double[] sorted, double percentile) {
        return sorted[(int) Math.ceil(sorted.length * percentile) - 1];
    }

    @FunctionalInterface
    private interface Save {

        void write(CompoundTag data, Path file) throws IOException;
    }
}
