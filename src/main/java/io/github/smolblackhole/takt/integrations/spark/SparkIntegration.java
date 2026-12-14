package io.github.smolblackhole.takt.integrations.spark;

import io.github.smolblackhole.takt.api.TaktExtension;
import net.minecraft.network.chat.Component;

public final class SparkIntegration implements TaktExtension {

    @Override
    public void register(Registration registration) {
        registration.status(server -> Component.literal(SparkStatus.snapshot()));
        registration.sampleContext(server -> Component.literal(SparkStatus.snapshot()));
    }
}
