package io.github.smolblackhole.takt.features.autosave;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

public final class PlayerNbtWriter {

    private PlayerNbtWriter() {}

    public static void write(CompoundTag tag, Path file) throws IOException {
        try (FileChannel channel =
                FileChannel.open(
                        file,
                        StandardOpenOption.WRITE,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING)) {
            var output =
                    new BufferedOutputStream(Channels.newOutputStream(channel)) {
                        @Override
                        public void close() throws IOException {
                            // NbtIo closes the stream before the channel can force the complete
                            // GZIP member
                            flush();
                        }
                    };
            NbtIo.writeCompressed(tag, output);
            channel.force(true);
        }
    }
}
