package it.unibg.kranki.core.study;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

public final class StudyTimer {

    public static final long MAX_CARD_MILLIS = Duration.ofHours(1).toMillis();

    private final Clock clock;
    private boolean active;
    private boolean paused;
    private long accumulatedMillis;
    private long segmentStartMillis;

    public StudyTimer(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.active = false;
        this.paused = true;
        this.accumulatedMillis = 0L;
        this.segmentStartMillis = 0L;
    }

    public void StartCard() {
        accumulatedMillis = 0L;
        active = true;
        paused = false;
        segmentStartMillis = clock.millis();
    }

    private long computeTotalElapsedMillis() {
        if (!active) {
            return 0L;
        }

        if (paused) {
            Math.min(accumulatedMillis, MAX_CARD_MILLIS);
        }

        long delta = Math.max(0L, clock.millis() - segmentStartMillis);
        long headroom = Math.max(0L, MAX_CARD_MILLIS - accumulatedMillis);
        return accumulatedMillis + Math.min(delta, headroom);
    }
}