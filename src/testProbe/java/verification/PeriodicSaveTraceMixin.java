package verification;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class PeriodicSaveTraceMixin {

    @Shadow
    private int ticksUntilAutosave;

    @Shadow
    public abstract int getTickCount();

    @Inject(method = "tickServer", at = @At("HEAD"))
    private void armTestAutosave(CallbackInfo info) throws IOException {
        Path request = Path.of("ARM_TEST_AUTOSAVE");
        if (Files.isRegularFile(request)) {
            ticksUntilAutosave = Integer.parseInt(Files.readString(request).trim());
            Files.delete(request);
            System.out.printf("AUTOSAVE_TEST_ARM remaining=%d%n", ticksUntilAutosave);
        }
    }

    @Inject(method = "autoSave", at = @At("HEAD"))
    private void recordAutosaveStart(CallbackInfo info) {
        System.out.printf("AUTOSAVE_TEST_BEGIN tick=%d%n", getTickCount());
    }

    @Inject(method = "autoSave", at = @At("RETURN"))
    private void recordAutosaveEnd(CallbackInfo info) {
        System.out.printf("AUTOSAVE_TEST_END tick=%d%n", getTickCount());
    }
}
