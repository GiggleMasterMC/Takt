package io.github.smolblackhole.takt.features.autosave;

import io.github.smolblackhole.takt.api.TaktExtension;
import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

public final class AutosaveStatus implements TaktExtension {

    @Override
    public void register(Registration registration) {
        registration.status(AutosaveStatus::snapshot);
    }

    private static Component snapshot(MinecraftServer server) {
        var stats = PlayerAutosaves.forServer(server).stats();
        var summary =
                "Takt autosaves: "
                        + stats.cycles()
                        + " | early player save attempts: "
                        + stats.earlyAttempts()
                        + " | deadline player save attempts: "
                        + stats.deadlineAttempts();
        var text = Component.literal(summary);
        if (stats.last() != null) {
            text.append(timingLine("Last autosave", stats.last()));
            if (stats.slowestDeadline() != stats.last()) {
                text.append(timingLine("Slowest deadline", stats.slowestDeadline()));
            }
        }
        return text;
    }

    private static String timingLine(String label, AutosaveStats.Timing timing) {
        return String.format(
                Locale.ROOT,
                "\n%s: deadline %.2f ms (player NBT %.2f ms, chunk saves %.2f ms, "
                        + "other %.2f ms) | early player saves %.2f ms (NBT %.2f ms)",
                label,
                toMillis(timing.deadlineNanos()),
                toMillis(timing.deadlinePlayerNbtNanos()),
                toMillis(timing.chunkNanos()),
                toMillis(timing.otherDeadlineNanos()),
                toMillis(timing.earlyNanos()),
                toMillis(timing.earlyPlayerNbtNanos()));
    }

    private static double toMillis(long nanos) {
        return nanos / 1_000_000.0;
    }
}
