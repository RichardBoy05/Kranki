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

    public void pause() {
        if (!active || paused) {
            return;
        } else {
            accumulatedMillis = computeTotalElapsedMillis();
            paused = true;
        }
    }

    public void resume() {
        if (!active || !paused) {
            return;
        } else {
            segmentStartMillis = clock.millis();
            paused = false;
        }
    }

    public long getcomputeTotalElapsedMillis() {
        return computeTotalElapsedMillis();
    }

    public long consumeElapsedMillis() {
        long elapsed = computeTotalElapsedMillis();
        active = false;
        paused = true;
        accumulatedMillis = 0L;
        segmentStartMillis = 0L;
        return elapsed;
    }

    public boolean isPaused() {
        return paused;
    }
}