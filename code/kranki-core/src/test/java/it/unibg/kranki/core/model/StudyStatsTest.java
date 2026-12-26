package it.unibg.kranki.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.types.ReviewRating;

/**
 * Unit tests for {@link StudyStats} daily review aggregation, monthly partition
 * tracking, remote partition merging, and streak calculation.
 *
 * <p>
 * Requirements: REQ-02, REQ-21, REQ-22.
 * </p>
 */
class StudyStatsTest {

    private static final LocalDate OCT_10 = LocalDate.of(2026, 10, 10);
    private static final LocalDate OCT_11 = LocalDate.of(2026, 10, 11);
    private static final LocalDate NOV_01 = LocalDate.of(2026, 11, 1);

    /**
     * Verifies empty initialization, omission of empty persisted entries on
     * restore, clean initial dirty tracking, and rejection of {@code null} map
     * keys/values.
     *
     * <p>
     * Requirements: REQ-02, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21: empty and restore filter empty entries and start with clean partitions")
    void emptyAndRestoreFilterEmptyEntriesAndStartClean() {
        StudyStats empty = StudyStats.empty();
        assertFalse(empty.hasUnsyncedPartitions());
        assertTrue(empty.getDirtyPartitions().isEmpty());
        assertTrue(empty.getAvailableMonths().isEmpty());
        assertTrue(empty.getAllDailyStats().isEmpty());
        assertEquals(0, empty.getTotalReviews());
        assertEquals(0L, empty.getTotalStudyTimeMillis());
        assertEquals(0, empty.getActiveStudyDays());
        assertEquals(0, empty.computeBestStreak());
        assertEquals(0, empty.computeCurrentStreak(OCT_10));
        assertEquals(DailyStats.empty(), empty.getDailyStatsOrEmpty(OCT_10));

        assertTrue(StudyStats.restore(null).getAllDailyStats().isEmpty());

        DailyStats activeDay = new DailyStats(1, 0, 2, 0, 4_000L, true);
        Map<LocalDate, DailyStats> persisted = new LinkedHashMap<>();
        persisted.put(OCT_10, DailyStats.empty());
        persisted.put(OCT_11, activeDay);

        StudyStats restored = StudyStats.restore(persisted);
        assertFalse(restored.hasUnsyncedPartitions());
        assertEquals(Optional.empty(), restored.findDailyStats(OCT_10));
        assertEquals(Optional.of(activeDay), restored.findDailyStats(OCT_11));

        Map<LocalDate, DailyStats> nullKeyMap = new HashMap<>();
        nullKeyMap.put(null, activeDay);
        assertThrows(NullPointerException.class, () -> StudyStats.restore(nullKeyMap));

        Map<LocalDate, DailyStats> nullValueMap = new HashMap<>();
        nullValueMap.put(OCT_10, null);
        assertThrows(NullPointerException.class, () -> StudyStats.restore(nullValueMap));
    }

    /**
     * Verifies review recording across multiple months, aggregate totals, partition
     * and range queries, and dirty partition lifecycle.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: recordReview updates aggregates, partitions, ranges, and dirty tracking")
    void recordReviewUpdatesAggregatesPartitionsAndDirtyTracking() {
        StudyStats stats = StudyStats.empty();

        stats.recordReview(OCT_10, ReviewRating.AGAIN, 1_000L, false);
        stats.recordReview(OCT_10, ReviewRating.GOOD, 2_000L, true);
        stats.recordReview(NOV_01, ReviewRating.EASY, 3_500L, true);

        YearMonth october = YearMonth.of(2026, 10);
        YearMonth november = YearMonth.of(2026, 11);

        assertTrue(stats.hasUnsyncedPartitions());
        assertEquals(Set.of(october, november), stats.getDirtyPartitions());
        assertEquals(List.of(october, november), List.copyOf(stats.getAvailableMonths()));
        assertEquals(3, stats.getTotalReviews());
        assertEquals(6_500L, stats.getTotalStudyTimeMillis());
        assertEquals(2, stats.getActiveStudyDays());

        Map<ReviewRating, Integer> ratingTotals = stats.getRatingTotals();
        assertEquals(1, ratingTotals.get(ReviewRating.AGAIN));
        assertEquals(0, ratingTotals.get(ReviewRating.HARD));
        assertEquals(1, ratingTotals.get(ReviewRating.GOOD));
        assertEquals(1, ratingTotals.get(ReviewRating.EASY));

        assertEquals(Set.of(OCT_10), stats.getPartition(october).keySet());
        assertEquals(Set.of(NOV_01), stats.getPartition(november).keySet());
        assertEquals(Set.of(OCT_10), stats.getHistoryRange(OCT_10, OCT_11).keySet());
        assertEquals(Set.of(OCT_10, NOV_01), stats.getHistoryRange(OCT_10, NOV_01).keySet());
        assertThrows(IllegalArgumentException.class, () -> stats.getHistoryRange(NOV_01, OCT_10));

        stats.markPartitionSynced(october);
        assertEquals(Set.of(november), stats.getDirtyPartitions());
        stats.markPartitionSynced(november);
        assertFalse(stats.hasUnsyncedPartitions());
    }

    /**
     * Verifies that
     * {@link StudyStats#updateStreakQualification(LocalDate, boolean)} ignores
     * missing or zero-review days, avoids redundant dirty marks, and updates
     * studied days when the qualification flag changes.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-22: updateStreakQualification updates only studied days when flag changes")
    void updateStreakQualificationChangesOnlyStudiedDays() {
        StudyStats stats = StudyStats.restore(Map.of(OCT_10, new DailyStats(0, 0, 0, 0, 500L, false), OCT_11,
                new DailyStats(0, 0, 1, 0, 1_000L, false)));

        assertFalse(stats.updateStreakQualification(NOV_01, true));
        assertFalse(stats.updateStreakQualification(OCT_10, true));
        assertFalse(stats.updateStreakQualification(OCT_11, false));
        assertFalse(stats.hasUnsyncedPartitions());

        assertTrue(stats.updateStreakQualification(OCT_11, true));
        assertTrue(stats.isStreakCompletedOn(OCT_11));
        assertEquals(Set.of(YearMonth.of(2026, 10)), stats.getDirtyPartitions());
    }

    /**
     * Verifies that preview methods return projected monthly partitions without
     * mutating in-memory daily records or dirty partition tracking.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: Preview methods compute projected partitions without mutating state")
    void previewMethodsProjectMonthlyPartitionsWithoutMutation() {
        DailyStats existing = new DailyStats(0, 0, 1, 0, 2_000L, false);
        StudyStats stats = StudyStats.restore(Map.of(OCT_10, existing));

        Map<LocalDate, DailyStats> reviewPreview = stats.previewReviewPartition(OCT_11, ReviewRating.HARD, 1_500L,
                true);
        assertEquals(2, reviewPreview.size());
        assertEquals(existing, reviewPreview.get(OCT_10));
        assertEquals(new DailyStats(0, 1, 0, 0, 1_500L, true), reviewPreview.get(OCT_11));
        assertEquals(Optional.empty(), stats.findDailyStats(OCT_11));
        assertFalse(stats.hasUnsyncedPartitions());

        assertEquals(Optional.empty(), stats.previewStreakQualificationPartition(NOV_01, true));
        assertEquals(Optional.empty(), stats.previewStreakQualificationPartition(OCT_10, false));

        Optional<Map<LocalDate, DailyStats>> streakPreview = stats.previewStreakQualificationPartition(OCT_10, true);
        assertTrue(streakPreview.isPresent());
        assertTrue(streakPreview.get().get(OCT_10).streakQualified());
        assertFalse(stats.isStreakCompletedOn(OCT_10));
        assertFalse(stats.hasUnsyncedPartitions());
    }

    /**
     * Verifies idempotent remote partition merging and failure atomicity when a
     * remote partition contains an entry belonging to a different month.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: mergePartition merges idempotently and rolls back atomically on wrong month")
    void mergePartitionMergesIdempotentlyAndIsAtomicOnInvalidMonth() {
        YearMonth october = YearMonth.of(2026, 10);
        StudyStats stats = StudyStats.restore(Map.of(OCT_10, new DailyStats(1, 0, 2, 0, 3_000L, false)));

        Map<LocalDate, DailyStats> remote = new LinkedHashMap<>();
        remote.put(OCT_10, new DailyStats(0, 1, 2, 0, 4_000L, true));
        remote.put(OCT_11, DailyStats.empty());

        assertTrue(stats.mergePartition(october, remote));
        assertEquals(new DailyStats(1, 1, 2, 0, 4_000L, true), stats.getDailyStatsOrEmpty(OCT_10));
        assertEquals(Optional.empty(), stats.findDailyStats(OCT_11));
        assertFalse(stats.hasUnsyncedPartitions());
        assertFalse(stats.mergePartition(october, remote));

        Map<LocalDate, DailyStats> invalidRemote = new LinkedHashMap<>();
        invalidRemote.put(OCT_11, new DailyStats(0, 0, 5, 0, 9_000L, true));
        invalidRemote.put(NOV_01, new DailyStats(0, 0, 1, 0, 1_000L, true));

        assertThrows(IllegalArgumentException.class, () -> stats.mergePartition(october, invalidRemote));
        assertEquals(Optional.empty(), stats.findDailyStats(OCT_11));
    }

    /**
     * Verifies all-time best streak calculation across consecutive qualified days,
     * unqualified study days, and calendar gaps.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-22: computeBestStreak returns longest consecutive sequence of qualified days")
    void computeBestStreakFindsLongestConsecutiveQualifiedRun() {
        DailyStats qualified = new DailyStats(0, 0, 1, 0, 1_000L, true);
        DailyStats unqualified = new DailyStats(1, 0, 0, 0, 1_000L, false);

        Map<LocalDate, DailyStats> history = new LinkedHashMap<>();
        history.put(LocalDate.of(2026, 10, 1), qualified);
        history.put(LocalDate.of(2026, 10, 2), qualified);
        history.put(LocalDate.of(2026, 10, 3), unqualified);
        history.put(LocalDate.of(2026, 10, 4), qualified);
        history.put(LocalDate.of(2026, 10, 5), qualified);
        history.put(LocalDate.of(2026, 10, 6), qualified);
        history.put(LocalDate.of(2026, 10, 8), qualified);

        StudyStats stats = StudyStats.restore(history);
        assertEquals(3, stats.computeBestStreak());
    }

    /**
     * Verifies active current streak calculation when today is qualified, when
     * today is pending but yesterday qualified, and when the streak is broken.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-22: computeCurrentStreak handles qualified today, pending today, and broken streaks")
    void computeCurrentStreakHandlesCompletedPendingAndBrokenStates() {
        DailyStats qualified = new DailyStats(0, 0, 1, 0, 1_000L, true);
        LocalDate day1 = LocalDate.of(2026, 10, 10);
        LocalDate day2 = LocalDate.of(2026, 10, 11);
        LocalDate day3 = LocalDate.of(2026, 10, 12);

        StudyStats stats = StudyStats.restore(Map.of(day1, qualified, day2, qualified));

        assertEquals(2, stats.computeCurrentStreak(day2));
        assertEquals(2, stats.computeCurrentStreak(day3));
        assertEquals(0, stats.computeCurrentStreak(day3.plusDays(1)));

        stats.recordReview(day3, ReviewRating.GOOD, 1_000L, true);
        assertEquals(3, stats.computeCurrentStreak(day3));

        assertThrows(NullPointerException.class, () -> stats.computeCurrentStreak(null));
    }
}