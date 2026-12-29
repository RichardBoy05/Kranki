package it.unibg.kranki.core.scheduling;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Unit tests for {@link Sm2Scheduler}.
 *
 * <p>Requirements: REQ-13.</p>
 */
class Sm2SchedulerTest {

    private static final LocalDate LOGICAL_TODAY = LocalDate.of(2026, 10, 15);
    private static final double DELTA = 1e-9;

    private Sm2Scheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new Sm2Scheduler();
    }

    /**
     * Verifies fixed initial intervals and unchanged ease/lapses for brand-new
     * cards across all ratings.
     *
     * <p>Requirements: REQ-13.</p>
     */
    @Test
    @DisplayName("REQ-13: Initial phase assigns fixed intervals without altering ease or lapses")
    void scheduleInitialNewCardAssignsFixedIntervals() {
        ReviewProgress initial = ReviewProgress.initial();

        ReviewProgress again = scheduler.schedule(initial, ReviewRating.AGAIN, LOGICAL_TODAY);
        ReviewProgress hard = scheduler.schedule(initial, ReviewRating.HARD, LOGICAL_TODAY);
        ReviewProgress good = scheduler.schedule(initial, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress easy = scheduler.schedule(initial, ReviewRating.EASY, LOGICAL_TODAY);

        assertAll(
                () -> assertFalse(again.isNew()),
                () -> assertEquals(0, again.getRepetitions()),
                () -> assertEquals(0, again.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY, again.getDueDate().orElseThrow()),
                () -> assertEquals(ReviewProgress.DEFAULT_EASE_FACTOR, again.getEaseFactor(), DELTA),
                () -> assertEquals(0, again.getLapses()),

                () -> assertEquals(1, hard.getRepetitions()),
                () -> assertEquals(1, hard.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(1), hard.getDueDate().orElseThrow()),
                () -> assertEquals(ReviewProgress.DEFAULT_EASE_FACTOR, hard.getEaseFactor(), DELTA),

                () -> assertEquals(1, good.getRepetitions()),
                () -> assertEquals(2, good.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(2), good.getDueDate().orElseThrow()),
                () -> assertEquals(ReviewProgress.DEFAULT_EASE_FACTOR, good.getEaseFactor(), DELTA),

                () -> assertEquals(1, easy.getRepetitions()),
                () -> assertEquals(4, easy.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(4), easy.getDueDate().orElseThrow()),
                () -> assertEquals(ReviewProgress.DEFAULT_EASE_FACTOR, easy.getEaseFactor(), DELTA));
    }

    /**
     * Verifies that cards with zero interval (same-day re-queued cards) follow
     * initial-phase intervals without further penalizing ease factor or lapses.
     *
     * <p>Requirements: REQ-13.</p>
     */
    @Test
    @DisplayName("REQ-13: Same-day re-queued card keeps existing ease and lapses")
    void scheduleSameDayRequeuedCardPreservesEaseAndLapses() {
        ReviewProgress requeued = new ReviewProgress(0, 0, 2.1, LOGICAL_TODAY, 2);

        ReviewProgress again = scheduler.schedule(requeued, ReviewRating.AGAIN, LOGICAL_TODAY);
        ReviewProgress good = scheduler.schedule(requeued, ReviewRating.GOOD, LOGICAL_TODAY);

        assertAll(
                () -> assertEquals(0, again.getRepetitions()),
                () -> assertEquals(0, again.getIntervalDays()),
                () -> assertEquals(2.1, again.getEaseFactor(), DELTA),
                () -> assertEquals(2, again.getLapses()),

                () -> assertEquals(1, good.getRepetitions()),
                () -> assertEquals(2, good.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(2), good.getDueDate().orElseThrow()),
                () -> assertEquals(2.1, good.getEaseFactor(), DELTA),
                () -> assertEquals(2, good.getLapses()));
    }

    /**
     * Verifies standard review-phase calculations for all four recall ratings.
     *
     * <p>Requirements: REQ-13.</p>
     */
    @Test
    @DisplayName("REQ-13: Review phase updates repetitions, ease factor, lapses, and intervals")
    void scheduleReviewPhaseAppliesStandardMultipliersAndEaseDeltas() {
        ReviewProgress current = new ReviewProgress(2, 10, 2.5, LOGICAL_TODAY, 1);

        ReviewProgress again = scheduler.schedule(current, ReviewRating.AGAIN, LOGICAL_TODAY);
        ReviewProgress hard = scheduler.schedule(current, ReviewRating.HARD, LOGICAL_TODAY);
        ReviewProgress good = scheduler.schedule(current, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress easy = scheduler.schedule(current, ReviewRating.EASY, LOGICAL_TODAY);

        assertAll(
                () -> assertEquals(0, again.getRepetitions()),
                () -> assertEquals(0, again.getIntervalDays()),
                () -> assertEquals(2.3, again.getEaseFactor(), DELTA),
                () -> assertEquals(2, again.getLapses()),
                () -> assertEquals(LOGICAL_TODAY, again.getDueDate().orElseThrow()),

                () -> assertEquals(3, hard.getRepetitions()),
                () -> assertEquals(12, hard.getIntervalDays()),
                () -> assertEquals(2.35, hard.getEaseFactor(), DELTA),
                () -> assertEquals(1, hard.getLapses()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(12), hard.getDueDate().orElseThrow()),

                () -> assertEquals(3, good.getRepetitions()),
                () -> assertEquals(25, good.getIntervalDays()),
                () -> assertEquals(2.5, good.getEaseFactor(), DELTA),
                () -> assertEquals(1, good.getLapses()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(25), good.getDueDate().orElseThrow()),

                () -> assertEquals(3, easy.getRepetitions()),
                () -> assertEquals(33, easy.getIntervalDays()),
                () -> assertEquals(2.65, easy.getEaseFactor(), DELTA),
                () -> assertEquals(1, easy.getLapses()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(33), easy.getDueDate().orElseThrow()));
    }

    /**
     * Verifies strict ascending interval separation across positive ratings even
     * on small intervals and minimum ease factor.
     *
     * <p>Requirements: REQ-13.</p>
     */
    @Test
    @DisplayName("REQ-13: Positive review intervals stay strictly increasing for small intervals and low ease")
    void scheduleReviewPhaseEnforcesStrictAscendingSeparation() {
        ReviewProgress oneDayCard = new ReviewProgress(1, 1, 2.5, LOGICAL_TODAY, 0);
        ReviewProgress minEaseSmallCard = new ReviewProgress(2, 2, 1.3, LOGICAL_TODAY, 0);

        ReviewProgress oneHard = scheduler.schedule(oneDayCard, ReviewRating.HARD, LOGICAL_TODAY);
        ReviewProgress oneGood = scheduler.schedule(oneDayCard, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress oneEasy = scheduler.schedule(oneDayCard, ReviewRating.EASY, LOGICAL_TODAY);

        ReviewProgress lowHard = scheduler.schedule(minEaseSmallCard, ReviewRating.HARD, LOGICAL_TODAY);
        ReviewProgress lowGood = scheduler.schedule(minEaseSmallCard, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress lowEasy = scheduler.schedule(minEaseSmallCard, ReviewRating.EASY, LOGICAL_TODAY);

        assertAll(
                () -> assertEquals(2, oneHard.getIntervalDays()),
                () -> assertEquals(3, oneGood.getIntervalDays()),
                () -> assertEquals(4, oneEasy.getIntervalDays()),
                () -> assertTrue(oneHard.getIntervalDays() < oneGood.getIntervalDays()),
                () -> assertTrue(oneGood.getIntervalDays() < oneEasy.getIntervalDays()),

                () -> assertEquals(3, lowHard.getIntervalDays()),
                () -> assertEquals(4, lowGood.getIntervalDays()),
                () -> assertEquals(5, lowEasy.getIntervalDays()),
                () -> assertTrue(lowHard.getIntervalDays() < lowGood.getIntervalDays()),
                () -> assertTrue(lowGood.getIntervalDays() < lowEasy.getIntervalDays()));
    }

    /**
     * Verifies that ease factor is floored at 1.3 and rounded to four decimal
     * places.
     *
     * <p>Requirements: REQ-13.</p>
     */
    @Test
    @DisplayName("REQ-13: Ease factor floors at 1.3 and rounds to four decimal places")
    void scheduleReviewPhaseFloorsAndRoundsEaseFactor() {
        ReviewProgress nearFloor = new ReviewProgress(3, 10, 1.35, LOGICAL_TODAY, 0);
        ReviewProgress belowFloor = new ReviewProgress(2, 10, 0.5, LOGICAL_TODAY, 0);
        ReviewProgress fractionalEase = new ReviewProgress(2, 10, 2.51234, LOGICAL_TODAY, 0);

        ReviewProgress afterAgain = scheduler.schedule(nearFloor, ReviewRating.AGAIN, LOGICAL_TODAY);
        ReviewProgress afterHard = scheduler.schedule(nearFloor, ReviewRating.HARD, LOGICAL_TODAY);
        ReviewProgress afterBelowFloorGood = scheduler.schedule(belowFloor, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress afterEasy = scheduler.schedule(fractionalEase, ReviewRating.EASY, LOGICAL_TODAY);

        assertAll(
                () -> assertEquals(1.3, afterAgain.getEaseFactor(), DELTA),
                () -> assertEquals(1.3, afterHard.getEaseFactor(), DELTA),
                () -> assertEquals(1.3, afterBelowFloorGood.getEaseFactor(), DELTA),
                () -> assertEquals(13, afterBelowFloorGood.getIntervalDays()),
                () -> assertEquals(2.6623, afterEasy.getEaseFactor(), DELTA));
    }

    /**
     * Verifies that very large intervals are clamped to the 36,500-day maximum.
     *
     * <p>Requirements: REQ-13.</p>
     */
    @Test
    @DisplayName("REQ-13: Review intervals are clamped at 36,500 days")
    void scheduleReviewPhaseClampsAtMaxIntervalDays() {
        ReviewProgress hugeInterval = new ReviewProgress(15, 30_000, 2.5, LOGICAL_TODAY, 0);

        ReviewProgress hard = scheduler.schedule(hugeInterval, ReviewRating.HARD, LOGICAL_TODAY);
        ReviewProgress good = scheduler.schedule(hugeInterval, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress easy = scheduler.schedule(hugeInterval, ReviewRating.EASY, LOGICAL_TODAY);

        assertAll(
                () -> assertEquals(36_000, hard.getIntervalDays()),
                () -> assertEquals(36_500, good.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(36_500), good.getDueDate().orElseThrow()),
                () -> assertEquals(36_500, easy.getIntervalDays()));
    }

    /**
     * Verifies deterministic pure output and independence from overdue due dates.
     *
     * <p>Requirements: REQ-13.</p>
     */
    @Test
    @DisplayName("REQ-13: Scheduling is deterministic, pure, and ignores overdue delays")
    void scheduleIsPureDeterministicAndIgnoresOverdueDelay() {
        ReviewProgress onTime = new ReviewProgress(3, 10, 2.5, LOGICAL_TODAY, 0);
        ReviewProgress overdue = new ReviewProgress(3, 10, 2.5, LOGICAL_TODAY.minusDays(20), 0);

        ReviewProgress firstRun = scheduler.schedule(onTime, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress secondRun = scheduler.schedule(onTime, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress overdueResult = scheduler.schedule(overdue, ReviewRating.GOOD, LOGICAL_TODAY);

        assertAll(
                () -> assertNotSame(onTime, firstRun),
                () -> assertEquals(firstRun, secondRun),
                () -> assertEquals(firstRun, overdueResult),
                () -> assertEquals(LOGICAL_TODAY, onTime.getDueDate().orElseThrow()));
    }

    /**
     * Verifies that null arguments are rejected with {@link NullPointerException}.
     *
     * <p>Requirements: REQ-13.</p>
     */
    @Test
    @DisplayName("REQ-13: Null arguments throw NullPointerException")
    void scheduleRejectsNullArguments() {
        ReviewProgress valid = ReviewProgress.initial();

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> scheduler.schedule(null, ReviewRating.GOOD, LOGICAL_TODAY)),
                () -> assertThrows(NullPointerException.class,
                        () -> scheduler.schedule(valid, null, LOGICAL_TODAY)),
                () -> assertThrows(NullPointerException.class,
                        () -> scheduler.schedule(valid, ReviewRating.GOOD, null)));
    }
}