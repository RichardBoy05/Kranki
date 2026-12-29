package it.unibg.kranki.core.study;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

/**
 * Pure, synchronous, clock-driven stopwatch that tracks active study time for a
 * single flashcard during a study session.
 *
 * <p>
 * This timer does not spawn background threads and does not perform automatic
 * inactivity detection: pausing and resuming are explicitly driven by callers
 * (for example, on window focus loss or manual pause). Both {@link #pause()}
 * and {@link #resume()} are idempotent, and elapsed durations are defensively
 * capped at {@link #MAX_CARD_MILLIS} to filter extreme outliers (such as system
 * sleep while a card remains open).
 * </p>
 *
 * <p>
 * Requirements: REQ-21.
 * </p>
 */
public final class StudyTimer {

    /**
     * Defensive upper bound (1 hour) applied to the tracked elapsed time of a
     * single flashcard to prevent extreme outliers from skewing study statistics.
     */
    public static final long MAX_CARD_MILLIS = Duration.ofHours(1).toMillis();

    private final Clock clock;
    private boolean active;
    private boolean paused;
    private long accumulatedMillis;
    private long segmentStartMillis;

    /**
     * Creates a new timer in an idle (stopped) state backed by the given clock.
     *
     * @param clock time source used to measure active study segments (must not be
     *              {@code null})
     * @throws NullPointerException if {@code clock} is {@code null}
     */
    public StudyTimer(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.active = false;
        this.paused = true;
        this.accumulatedMillis = 0L;
        this.segmentStartMillis = 0L;
    }

    /**
     * Resets any previous count and starts timing a newly displayed flashcard.
     */
    public void startCard() {
        accumulatedMillis = 0L;
        active = true;
        paused = false;
        segmentStartMillis = clock.millis();
    }

    /**
     * Accumulates the active time elapsed so far and pauses the timer.
     *
     * <p>
     * This operation is idempotent: calling it while the timer is already paused or
     * idle has no effect.
     * </p>
     */
    public void pause() {
        if (!active || paused) {
            return;
        }
        accumulatedMillis = computeTotalElapsedMillis();
        paused = true;
    }

    /**
     * Resumes timing the current flashcard from the current clock instant.
     *
     * <p>
     * This operation is idempotent and is a safe no-op if the timer is already
     * running or if no card is currently active.
     * </p>
     */
    public void resume() {
        if (!active || !paused) {
            return;
        }
        segmentStartMillis = clock.millis();
        paused = false;
    }

    /**
     * Stops the timer, returns the active elapsed time accumulated for the current
     * flashcard (capped at {@link #MAX_CARD_MILLIS}), and resets the timer to idle.
     *
     * @return non-negative active elapsed milliseconds for the finished card
     */
    public long consumeElapsedMillis() {
        long elapsed = computeTotalElapsedMillis();
        active = false;
        paused = true;
        accumulatedMillis = 0L;
        segmentStartMillis = 0L;
        return elapsed;
    }

    /**
     * Returns a non-destructive snapshot of the active elapsed time accumulated so
     * far for the current flashcard (capped at {@link #MAX_CARD_MILLIS}), or
     * {@code 0} if no card is active.
     *
     * @return non-negative active elapsed milliseconds
     */
    public long getCurrentElapsedMillis() {
        return computeTotalElapsedMillis();
    }

    /**
     * Returns whether the timer is currently stopped (either idle or explicitly
     * paused).
     *
     * @return {@code true} if not actively counting time, {@code false} otherwise
     */
    public boolean isPaused() {
        return paused;
    }

    private long computeTotalElapsedMillis() {
        if (!active) {
            return 0L;
        }
        if (paused) {
            return Math.min(accumulatedMillis, MAX_CARD_MILLIS);
        }
        long delta = Math.max(0L, clock.millis() - segmentStartMillis);
        long headroom = Math.max(0L, MAX_CARD_MILLIS - accumulatedMillis);
        return accumulatedMillis + Math.min(delta, headroom);
    }
}
