package io.github.smolblackhole.takt.mixins;

import io.github.smolblackhole.takt.autosave.PlayerNbtWriter;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(PlayerDataStorage.class)
abstract class PlayerDataStorageMixin {

    @Redirect(
            method = "save",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/NbtIo;writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V"),
            require = 1,
            allow = 1)
    private void takt$writePlayerNbt(CompoundTag tag, Path file) throws IOException {
        PlayerNbtWriter.write(tag, file);
    }
}
