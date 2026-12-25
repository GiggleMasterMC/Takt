package verification;

import io.github.smolblackhole.takt.features.autosave.PlayerNbtWriter;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(PlayerNbtWriter.class)
abstract class ForceFailureMixin {

    @Redirect(
            method = "write",
            at = @At(value = "INVOKE", target = "Ljava/nio/channels/FileChannel;force(Z)V"))
    private static void failForceOnRequest(FileChannel channel, boolean metadata)
            throws IOException {
        if (Files.exists(Path.of("FAIL_PLAYER_FORCE"))
                || Files.deleteIfExists(Path.of("FAIL_NEXT_PLAYER_FORCE"))) {
            throw new IOException("Expected test failure while forcing player NBT");
        }
        channel.force(metadata);
    }
}
