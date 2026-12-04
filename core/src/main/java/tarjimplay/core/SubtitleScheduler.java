package tarjimplay.core;

import java.util.Optional;

/**
 * Decides which recognized lines reach the overlay.
 * OCR runs on every frame, so the same line often arrives many times in a row.
 * This class drops repeats, and keeps each accepted line on screen long enough to read.
 */
public final class SubtitleScheduler {
    private final long minDurationMs;
    private final long maxDurationMs;
    private final long msPerChar;
    private final long repeatWindowMs;

    private String lastText;
    private long lastSeenMs = Long.MIN_VALUE;
    private String shownText;
    private long shownUntilMs = Long.MIN_VALUE;

    public SubtitleScheduler(long minDurationMs, long maxDurationMs, long msPerChar, long repeatWindowMs) {
        if (minDurationMs <= 0 || maxDurationMs < minDurationMs || msPerChar <= 0 || repeatWindowMs < 0) {
            throw new IllegalArgumentException("invalid scheduler settings");
        }
        this.minDurationMs = minDurationMs;
        this.maxDurationMs = maxDurationMs;
        this.msPerChar = msPerChar;
        this.repeatWindowMs = repeatWindowMs;
    }

    /**
     * Offers a recognized line at time nowMs.
     * Returns true when the line is accepted and should be shown.
     */
    public boolean offer(String text, long nowMs) {
        String norm = TranslationMemory.key(text);
        if (norm.isEmpty()) return false;

        boolean sameAsLast = norm.equals(lastText) && nowMs - lastSeenMs <= repeatWindowMs;
        lastText = norm;
        lastSeenMs = nowMs;
        if (sameAsLast) return false;

        // Same line still on screen: do not restart its timer.
        if (norm.equals(shownText) && nowMs < shownUntilMs) return false;

        shownText = norm;
        shownUntilMs = nowMs + durationFor(norm);
        return true;
    }

    /** The line that should be on screen at nowMs, if any. */
    public Optional<String> visibleAt(long nowMs) {
        return nowMs < shownUntilMs ? Optional.ofNullable(shownText) : Optional.empty();
    }

    long durationFor(String text) {
        long d = text.length() * msPerChar;
        return Math.max(minDurationMs, Math.min(maxDurationMs, d));
    }
}
