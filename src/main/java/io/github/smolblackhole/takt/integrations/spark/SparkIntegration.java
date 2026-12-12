package io.github.smolblackhole.takt.integrations.spark;

import io.github.smolblackhole.takt.api.TaktExtension;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

public final class SparkIntegration implements TaktExtension {

    @Override
    public void register(Registration registration) {
        if (FabricLoader.getInstance().isModLoaded("spark")) {
            registration.status(server -> Component.literal(SparkStatus.snapshot()));
        }
    }
}
