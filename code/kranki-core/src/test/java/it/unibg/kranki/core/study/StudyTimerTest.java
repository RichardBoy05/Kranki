package it.unibg.kranki.core.study;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link StudyTimer} active time tracking, idempotent
 * pause/resume behavior, and outlier capping.
 *
 * <p>
 * Requirements: REQ-21.
 * </p>
 */
class StudyTimerTest {

    /**
     * Verifies initial idle state, safe no-op pause/resume while idle, and
     * rejection of a {@code null} clock.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-21: StudyTimer starts idle, ignores pause/resume when idle, and rejects null clock")
    void startsIdleAndRejectsNullClock() {
        assertThrows(NullPointerException.class, () -> new StudyTimer(null));

        MutableClock clock = new MutableClock(Instant.parse("2026-10-15T10:00:00Z"));
        StudyTimer timer = new StudyTimer(clock);

        assertTrue(timer.isPaused());
        assertEquals(0L, timer.getCurrentElapsedMillis());

        timer.pause();
        timer.resume();
        clock.advanceMillis(5_000L);
        assertTrue(timer.isPaused());
        assertEquals(0L, timer.consumeElapsedMillis());
    }

    /**
     * Verifies that active segments accumulate accurately while paused intervals
     * are excluded, with idempotent pause/resume and reset on consumption.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-21: StudyTimer tracks active time, excludes paused intervals, and resets on consume")
    void tracksActiveTimeAndExcludesPausedIntervalsIdempotently() {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-15T10:00:00Z"));
        StudyTimer timer = new StudyTimer(clock);

        timer.startCard();
        assertFalse(timer.isPaused());

        clock.advanceMillis(2_500L);
        assertEquals(2_500L, timer.getCurrentElapsedMillis());

        timer.pause();
        timer.pause();
        assertTrue(timer.isPaused());

        clock.advanceMillis(10_000L);
        assertEquals(2_500L, timer.getCurrentElapsedMillis());

        timer.resume();
        timer.resume();
        assertFalse(timer.isPaused());

        clock.advanceMillis(1_500L);
        assertEquals(4_000L, timer.getCurrentElapsedMillis());
        assertEquals(4_000L, timer.consumeElapsedMillis());

        assertTrue(timer.isPaused());
        assertEquals(0L, timer.getCurrentElapsedMillis());
    }

    /**
     * Verifies that elapsed duration for a single card is defensively capped at
     * {@link StudyTimer#MAX_CARD_MILLIS} across continuous and resumed segments.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-21: StudyTimer caps single-card elapsed time at MAX_CARD_MILLIS")
    void capsElapsedTimeAtMaxCardMillis() {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-15T10:00:00Z"));
        StudyTimer timer = new StudyTimer(clock);

        timer.startCard();
        clock.advanceMillis(Duration.ofHours(2).toMillis());
        assertEquals(StudyTimer.MAX_CARD_MILLIS, timer.getCurrentElapsedMillis());
        assertEquals(StudyTimer.MAX_CARD_MILLIS, timer.consumeElapsedMillis());

        timer.startCard();
        clock.advanceMillis(Duration.ofMinutes(45).toMillis());
        timer.pause();
        timer.resume();
        clock.advanceMillis(Duration.ofMinutes(30).toMillis());
        assertEquals(StudyTimer.MAX_CARD_MILLIS, timer.consumeElapsedMillis());
    }

    /**
     * Verifies that restarting on a new card clears previous time and backward
     * clock adjustments never yield negative elapsed durations.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-21: startCard resets prior time and backward clock jumps clamp to zero")
    void handlesRestartAndBackwardClockJumpSafely() {
        MutableClock clock = new MutableClock(Instant.parse("2026-10-15T10:00:00Z"));
        StudyTimer timer = new StudyTimer(clock);

        timer.startCard();
        clock.advanceMillis(3_000L);
        timer.startCard();
        assertEquals(0L, timer.getCurrentElapsedMillis());

        clock.advanceMillis(-5_000L);
        assertEquals(0L, timer.getCurrentElapsedMillis());
        assertEquals(0L, timer.consumeElapsedMillis());
    }

    /**
     * Controllable test {@link Clock} allowing deterministic time progression.
     */
    private static final class MutableClock extends Clock {

        private Instant current;
        private final ZoneId zone;

        private MutableClock(Instant initial) {
            this(initial, ZoneOffset.UTC);
        }

        private MutableClock(Instant initial, ZoneId zone) {
            this.current = initial;
            this.zone = zone;
        }

        private void advanceMillis(long deltaMillis) {
            this.current = this.current.plusMillis(deltaMillis);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId targetZone) {
            return new MutableClock(current, targetZone);
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}