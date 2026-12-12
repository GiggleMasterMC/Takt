package taktprobe;

import io.github.smolblackhole.takt.api.TaktExtension;

import net.minecraft.network.chat.Component;

public final class StatusProbe implements TaktExtension {

    @Override
    public void register(Registration registration) {
        registration.status(server -> Component.literal("Takt test extension active"));
    }
}
