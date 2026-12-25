package io.github.smolblackhole.takt.features.autosave;

public record AutosaveStats(
        long cycles,
        long earlyAttempts,
        long deadlineAttempts,
        Timing last,
        Timing slowestDeadline) {

    public record Timing(
            long deadlineNanos,
            long deadlinePlayerNbtNanos,
            long chunkNanos,
            long earlyNanos,
            long earlyPlayerNbtNanos) {

        public long otherDeadlineNanos() {
            return deadlineNanos - deadlinePlayerNbtNanos - chunkNanos;
        }
    }
}
