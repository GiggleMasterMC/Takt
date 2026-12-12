package io.github.smolblackhole.takt.autosave;

import io.github.smolblackhole.takt.api.TaktExtension;

import net.minecraft.network.chat.Component;

public final class AutosaveStatus implements TaktExtension {

    @Override
    public void register(Registration registration) {
        registration.status(server -> {
            var stats = ((AutosaveStats.Source) server).takt$autosaveStats();
            return Component.literal("Takt autosaves: " + stats.cycles()
                    + " | early player save attempts: " + stats.earlyAttempts()
                    + " | deadline player save attempts: " + stats.deadlineAttempts());
        });
    }
}
