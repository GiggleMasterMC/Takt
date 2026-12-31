package io.github.smolblackhole.takt.features.templateconversion;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** Snapshot missing compressed inputs without keeping packs open or retaining all bytes on heap */
final class TemplateInputs implements AutoCloseable {

    private static final int EARLY_BYTES_LIMIT = 8 * 1024 * 1024;

    record Missing(Identifier id, long offset, int length) {}

    final Map<String, @Nullable Missing> entries = new LinkedHashMap<>();
    boolean missingLayout;
    final Map<String, byte[]> early = new ConcurrentHashMap<>();
    private int earlyBytes;
    private SeekableByteChannel channel;

    void append(Path directory, String key, Identifier id, byte[] bytes) throws IOException {
        if (channel == null) {
            var file = Files.createTempFile(directory, "template-inputs-", ".tmp");
            try {
                channel =
                        Files.newByteChannel(
                                file,
                                StandardOpenOption.READ,
                                StandardOpenOption.WRITE,
                                StandardOpenOption.DELETE_ON_CLOSE);
            } catch (IOException failure) {
                Files.deleteIfExists(file);
                throw failure;
            }
        }
        entries.put(key, new Missing(id, channel.position(), bytes.length));
        var buffer = ByteBuffer.wrap(bytes);
        while (buffer.hasRemaining()) {
            channel.write(buffer);
        }
    }

    boolean allReused() {
        return channel == null && !missingLayout;
    }

    void publishEarly(String key, byte[] bytes) {
        if (bytes.length <= EARLY_BYTES_LIMIT - earlyBytes) {
            early.put(key, bytes);
            earlyBytes += bytes.length;
        }
    }

    byte[] read(Missing input) throws IOException {
        channel.position(input.offset());
        var buffer = ByteBuffer.allocate(input.length());
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) < 0) {
                throw new EOFException("Incomplete snapshot for " + input.id());
            }
        }
        return buffer.array();
    }

    @Override
    public void close() throws IOException {
        if (channel != null) {
            channel.close();
        }
    }
}
