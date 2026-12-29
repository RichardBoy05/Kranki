package it.unibg.kranki.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.types.ReviewRating;

/**
 * Unit tests for {@link DailyStats} invariants, review accumulation, streak
 * qualification toggling, and idempotent remote-sync merging.
 *
 * <p>
 * Requirements: REQ-02, REQ-21, REQ-22.
 * </p>
 */
class DailyStatsTest {

    /**
     * Verifies that {@link DailyStats#empty()} starts with zero counters, zero
     * study time, and unqualified streak status.
     *
     * <p>
     * Requirements: REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-21, REQ-22: Empty daily stats contain zero counts and unqualified streak")
    void emptyCreatesZeroedInactiveStats() {
        DailyStats empty = DailyStats.empty();

        assertTrue(empty.isEmpty());
        assertEquals(0, empty.totalReviews());
        assertEquals(0, empty.positiveReviews());
        assertEquals(0L, empty.studyTimeMillis());
        assertFalse(empty.streakQualified());
        for (ReviewRating rating : ReviewRating.values()) {
            assertEquals(0, empty.countFor(rating));
        }
    }

    /**
     * Verifies that negative counters, negative duration, total review overflow,
     * and streak qualification with zero reviews are rejected.
     *
     * <p>
     * Requirements: REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-21, REQ-22: Constructor rejects negative values, overflow, and zero-review streak")
    void constructorRejectsInvalidInvariants() {
        assertThrows(IllegalArgumentException.class, () -> new DailyStats(-1, 0, 0, 0, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> new DailyStats(0, -1, 0, 0, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> new DailyStats(0, 0, -1, 0, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> new DailyStats(0, 0, 0, -1, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> new DailyStats(0, 0, 0, 0, -1L, false));
        assertThrows(IllegalArgumentException.class, () -> new DailyStats(Integer.MAX_VALUE, 1, 0, 0, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> new DailyStats(0, 0, 0, 0, 1_000L, true));
    }

    /**
     * Verifies that recording reviews increments the matching rating counter,
     * accumulates active study time, updates totals and streak qualification, and
     * rejects invalid inputs or overflows.
     *
     * <p>
     * Requirements: REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-21, REQ-22: recordReview updates rating counters, time, totals, and validates inputs")
    void recordReviewUpdatesAllRatingsTimeTotalsAndValidatesInputs() {
        DailyStats stats = DailyStats.empty().recordReview(ReviewRating.AGAIN, 1_500L, false)
                .recordReview(ReviewRating.HARD, 2_000L, false).recordReview(ReviewRating.GOOD, 2_500L, false)
                .recordReview(ReviewRating.EASY, 1_000L, true);

        assertFalse(stats.isEmpty());
        assertEquals(1, stats.countFor(ReviewRating.AGAIN));
        assertEquals(1, stats.countFor(ReviewRating.HARD));
        assertEquals(1, stats.countFor(ReviewRating.GOOD));
        assertEquals(1, stats.countFor(ReviewRating.EASY));
        assertEquals(4, stats.totalReviews());
        assertEquals(3, stats.positiveReviews());
        assertEquals(7_000L, stats.studyTimeMillis());
        assertTrue(stats.streakQualified());

        assertThrows(NullPointerException.class, () -> stats.countFor(null));
        assertThrows(NullPointerException.class, () -> stats.recordReview(null, 100L, false));
        assertThrows(IllegalArgumentException.class, () -> stats.recordReview(ReviewRating.GOOD, -1L, false));

        DailyStats maxAgain = new DailyStats(Integer.MAX_VALUE, 0, 0, 0, 0L, false);
        assertThrows(ArithmeticException.class, () -> maxAgain.recordReview(ReviewRating.AGAIN, 0L, false));
        assertThrows(IllegalArgumentException.class, () -> maxAgain.recordReview(ReviewRating.GOOD, 0L, false));

        DailyStats maxTime = new DailyStats(0, 0, 0, 0, Long.MAX_VALUE, false);
        assertThrows(ArithmeticException.class, () -> maxTime.recordReview(ReviewRating.EASY, 1L, false));
    }

    /**
     * Verifies that {@link DailyStats#isEmpty()} returns {@code false} when study
     * time is non-zero even with zero reviews.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-21: isEmpty returns false when study time is recorded")
    void isEmptyReturnsFalseWhenStudyTimeIsRecordedWithoutReviews() {
        DailyStats timeOnly = new DailyStats(0, 0, 0, 0, 500L, false);
        assertFalse(timeOnly.isEmpty());
    }

    /**
     * Verifies that {@link DailyStats#withStreakQualified(boolean)} toggles streak
     * qualification, returns the same instance when unchanged, and rejects enabling
     * streak on a zero-review day.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-22: withStreakQualified toggles flag, reuses unchanged instance, and guards zero reviews")
    void withStreakQualifiedTogglesFlagAndGuardsZeroReviews() {
        DailyStats studied = DailyStats.empty().recordReview(ReviewRating.GOOD, 1_000L, false);

        assertSame(studied, studied.withStreakQualified(false));

        DailyStats qualified = studied.withStreakQualified(true);
        assertTrue(qualified.streakQualified());
        assertSame(qualified, qualified.withStreakQualified(true));
        assertFalse(qualified.withStreakQualified(false).streakQualified());

        DailyStats empty = DailyStats.empty();
        assertThrows(IllegalArgumentException.class, () -> empty.withStreakQualified(true));
    }

    /**
     * Verifies that {@link DailyStats#merge(DailyStats)} performs component-wise
     * maximum on counters and time and logical OR on streak qualification, staying
     * commutative and idempotent.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: merge combines snapshots commutatively and idempotently")
    void mergeCombinesSnapshotsCommutativelyAndIdempotently() {
        DailyStats local = new DailyStats(2, 1, 5, 0, 12_000L, false);
        DailyStats remote = new DailyStats(1, 3, 4, 2, 18_000L, true);

        DailyStats merged = local.merge(remote);
        assertEquals(new DailyStats(2, 3, 5, 2, 18_000L, true), merged);
        assertEquals(merged, remote.merge(local));
        assertEquals(merged, merged.merge(merged));
        assertThrows(NullPointerException.class, () -> local.merge(null));
    }
}