package io.github.smolblackhole.takt.autosave;

public record AutosaveStats(long cycles, long earlyAttempts, long deadlineAttempts) {

    public interface Source {

        AutosaveStats takt$autosaveStats();
    }
}
