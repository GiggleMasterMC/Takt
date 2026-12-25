package verification;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

final class SaveSnapshots {
    private SaveSnapshots() {}

    static void verifyPair(
            Path control,
            Path candidate,
            int player,
            CompoundTag fixture,
            int lastLevel,
            long byteLimit)
            throws IOException {
        var expected = fixture.copy();
        String name = "player-" + player + ".dat";
        verify(control, candidate, name, expected, lastLevel, byteLimit);
        verify(control, candidate, name + "_old", expected, lastLevel - 1, byteLimit);
    }

    private static void verify(
            Path control,
            Path candidate,
            String name,
            CompoundTag expected,
            int level,
            long byteLimit)
            throws IOException {
        var file = candidate.resolve(name);
        expected.putInt("XpLevel", level);
        if (Files.mismatch(control.resolve(name), file) != -1) {
            throw new AssertionError("Save bytes differ: " + file);
        }
        if (!expected.equals(NbtIo.readCompressed(file, NbtAccounter.create(byteLimit)))) {
            throw new AssertionError("Unexpected NBT at XP level " + level + ": " + file);
        }
    }
}
