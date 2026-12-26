package it.unibg.kranki.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ReviewProgress} scheduling state validation, due-date
 * evaluation, and manual due-date overrides.
 *
 * <p>
 * Requirements: REQ-13, REQ-17.
 * </p>
 */
class ReviewProgressTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 15);

    /**
     * Verifies that {@link ReviewProgress#initial()} creates an unstudied card
     * progress with default ease factor and no due date.
     *
     * <p>
     * Requirements: REQ-13.
     * </p>
     */
    @Test
    @DisplayName("REQ-13: Initial progress has default ease, zero counters, and no due date")
    void initialCreatesUnstudiedProgressWithDefaultEase() {
        ReviewProgress initial = ReviewProgress.initial();

        assertTrue(initial.isNew());
        assertEquals(0, initial.getRepetitions());
        assertEquals(0, initial.getIntervalDays());
        assertEquals(ReviewProgress.DEFAULT_EASE_FACTOR, initial.getEaseFactor());
        assertEquals(Optional.empty(), initial.getDueDate());
        assertEquals(0, initial.getLapses());
        assertFalse(initial.isDue(TODAY));
    }

    /**
     * Verifies that valid scheduling parameters are stored accurately for studied
     * cards.
     *
     * <p>
     * Requirements: REQ-13.
     * </p>
     */
    @Test
    @DisplayName("REQ-13: Valid constructor stores scheduling parameters accurately")
    void constructorStoresValidatedSchedulingValues() {
        LocalDate dueDate = TODAY.plusDays(6);
        ReviewProgress progress = new ReviewProgress(3, 6, 2.35, dueDate, 1);

        assertFalse(progress.isNew());
        assertEquals(3, progress.getRepetitions());
        assertEquals(6, progress.getIntervalDays());
        assertEquals(2.35, progress.getEaseFactor());
        assertEquals(Optional.of(dueDate), progress.getDueDate());
        assertEquals(1, progress.getLapses());
    }

    /**
     * Verifies that invalid numeric parameters and {@code null} due dates are
     * rejected upon construction.
     *
     * <p>
     * Requirements: REQ-13.
     * </p>
     */
    @Test
    @DisplayName("REQ-13: Constructor rejects negative counters, invalid ease, and null due date")
    void constructorRejectsInvalidParameters() {
        assertThrows(IllegalArgumentException.class, () -> new ReviewProgress(-1, 1, 2.5, TODAY, 0));
        assertThrows(IllegalArgumentException.class, () -> new ReviewProgress(1, -1, 2.5, TODAY, 0));
        assertThrows(IllegalArgumentException.class, () -> new ReviewProgress(1, 1, 0.0, TODAY, 0));
        assertThrows(IllegalArgumentException.class, () -> new ReviewProgress(1, 1, -1.5, TODAY, 0));
        assertThrows(IllegalArgumentException.class, () -> new ReviewProgress(1, 1, Double.NaN, TODAY, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new ReviewProgress(1, 1, Double.POSITIVE_INFINITY, TODAY, 0));
        assertThrows(NullPointerException.class, () -> new ReviewProgress(1, 1, 2.5, null, 0));
        assertThrows(IllegalArgumentException.class, () -> new ReviewProgress(1, 1, 2.5, TODAY, -1));
    }

    /**
     * Verifies due-date evaluation for overdue, due-today, future, and {@code null}
     * reference dates.
     *
     * <p>
     * Requirements: REQ-13.
     * </p>
     */
    @Test
    @DisplayName("REQ-13: isDue returns true for overdue and today cards, false for future cards")
    void isDueEvaluatesOverdueTodayAndFutureDates() {
        ReviewProgress overdue = new ReviewProgress(2, 4, 2.5, TODAY.minusDays(1), 0);
        ReviewProgress dueToday = new ReviewProgress(2, 4, 2.5, TODAY, 0);
        ReviewProgress future = new ReviewProgress(2, 4, 2.5, TODAY.plusDays(1), 0);

        assertTrue(overdue.isDue(TODAY));
        assertTrue(dueToday.isDue(TODAY));
        assertFalse(future.isDue(TODAY));
        assertThrows(NullPointerException.class, () -> dueToday.isDue(null));
    }

    /**
     * Verifies that forcing a due date to {@code logicalToday} preserves existing
     * repetitions and interval while scheduling new cards for today.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: Forcing due date to today preserves existing phase and schedules new cards")
    void withForcedDueDateForTodayPreservesExistingPhaseAndSchedulesNewCard() {
        ReviewProgress newForced = ReviewProgress.initial().withForcedDueDate(TODAY, TODAY);
        assertFalse(newForced.isNew());
        assertEquals(0, newForced.getRepetitions());
        assertEquals(0, newForced.getIntervalDays());
        assertEquals(Optional.of(TODAY), newForced.getDueDate());
        assertTrue(newForced.isDue(TODAY));

        ReviewProgress existing = new ReviewProgress(4, 15, 2.3, TODAY.plusDays(10), 2);
        ReviewProgress existingForced = existing.withForcedDueDate(TODAY, TODAY);
        assertEquals(4, existingForced.getRepetitions());
        assertEquals(15, existingForced.getIntervalDays());
        assertEquals(2.3, existingForced.getEaseFactor());
        assertEquals(2, existingForced.getLapses());
        assertEquals(Optional.of(TODAY), existingForced.getDueDate());
    }

    /**
     * Verifies that forcing a future due date sets the interval to the day offset,
     * ensures at least one repetition, and clamps extremely distant intervals.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: Forcing future due date updates interval, ensures repetition >= 1, and clamps max interval")
    void withForcedDueDateInFutureUpdatesIntervalAndClampsMaximum() {
        LocalDate targetFuture = TODAY.plusDays(12);
        ReviewProgress fromNew = ReviewProgress.initial().withForcedDueDate(targetFuture, TODAY);
        assertEquals(1, fromNew.getRepetitions());
        assertEquals(12, fromNew.getIntervalDays());
        assertEquals(Optional.of(targetFuture), fromNew.getDueDate());

        ReviewProgress consolidated = new ReviewProgress(5, 20, 2.4, TODAY.plusDays(2), 1);
        ReviewProgress fromConsolidated = consolidated.withForcedDueDate(targetFuture, TODAY);
        assertEquals(5, fromConsolidated.getRepetitions());
        assertEquals(12, fromConsolidated.getIntervalDays());
        assertEquals(2.4, fromConsolidated.getEaseFactor());
        assertEquals(1, fromConsolidated.getLapses());

        LocalDate farFuture = TODAY.plusDays(40_000);
        ReviewProgress clamped = consolidated.withForcedDueDate(farFuture, TODAY);
        assertEquals(36_500, clamped.getIntervalDays());
        assertEquals(Optional.of(farFuture), clamped.getDueDate());
    }

    /**
     * Verifies that forcing a due date before {@code logicalToday} or passing
     * {@code null} arguments is rejected.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: Forcing a past or null due date is rejected")
    void withForcedDueDateRejectsPastAndNullDates() {
        ReviewProgress progress = ReviewProgress.initial();
        LocalDate yesterday = TODAY.minusDays(1);

        assertThrows(IllegalArgumentException.class, () -> progress.withForcedDueDate(yesterday, TODAY));
        assertThrows(NullPointerException.class, () -> progress.withForcedDueDate(null, TODAY));
        assertThrows(NullPointerException.class, () -> progress.withForcedDueDate(TODAY, null));
    }

    /**
     * Verifies value-based equality and hash code consistency across all fields.
     */
    @Test
    void equalsAndHashCodeCompareAllSchedulingFields() {
        ReviewProgress first = new ReviewProgress(2, 5, 2.5, TODAY, 1);
        ReviewProgress sameReference = first;
        ReviewProgress equal = new ReviewProgress(2, 5, 2.5, TODAY, 1);
        ReviewProgress differentLapses = new ReviewProgress(2, 5, 2.5, TODAY, 2);
        Object differentType = "not-a-progress";

        assertEquals(first, sameReference);
        assertEquals(first, equal);
        assertEquals(first.hashCode(), equal.hashCode());
        assertNotEquals(first, differentLapses);
        assertNotEquals(first, differentType);
    }
}