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

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Unit tests for {@link ExamModeScheduler}.
 *
 * <p>Requirements: REQ-14.</p>
 */
class ExamModeSchedulerTest {

    private static final LocalDate LOGICAL_TODAY = LocalDate.of(2026, 10, 15);
    private static final double DELTA = 1e-9;

    private Sm2Scheduler baseScheduler;

    @BeforeEach
    void setUp() {
        baseScheduler = new Sm2Scheduler();
    }

    /**
     * Verifies constructor validation on null delegate and null exam deadline.
     *
     * <p>Requirements: REQ-14.</p>
     */
    @Test
    @DisplayName("REQ-14: Constructor rejects null delegate and throws ValidationException on null deadline")
    void constructorValidatesArguments() {
        LocalDate futureDeadline = LOGICAL_TODAY.plusDays(5);

        ValidationException exception = assertThrows(ValidationException.class,
                () -> new ExamModeScheduler(baseScheduler, null));

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> new ExamModeScheduler(null, futureDeadline)),
                () -> assertEquals(ErrorCode.DECK_INVALID_EXAM_DEADLINE, exception.getErrorCode()));
    }

    /**
     * Verifies harmonic compression on review intervals while keeping AGAIN at 0
     * days and positive reviews strictly before the exam deadline.
     *
     * <p>Requirements: REQ-14.</p>
     */
    @Test
    @DisplayName("REQ-14: Compresses positive intervals below exam eve while keeping AGAIN on same day")
    void scheduleCompressesPositiveIntervalsAndPreservesAgain() throws ValidationException {
        LocalDate examDeadline = LOGICAL_TODAY.plusDays(11);
        LocalDate examEve = examDeadline.minusDays(1);
        ExamModeScheduler scheduler = new ExamModeScheduler(baseScheduler, examDeadline);
        ReviewProgress current = new ReviewProgress(2, 10, 2.5, LOGICAL_TODAY, 1);

        ReviewProgress again = scheduler.schedule(current, ReviewRating.AGAIN, LOGICAL_TODAY);
        ReviewProgress hard = scheduler.schedule(current, ReviewRating.HARD, LOGICAL_TODAY);
        ReviewProgress good = scheduler.schedule(current, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress easy = scheduler.schedule(current, ReviewRating.EASY, LOGICAL_TODAY);

        assertAll(
                () -> assertEquals(0, again.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY, again.getDueDate().orElseThrow()),
                () -> assertEquals(2.3, again.getEaseFactor(), DELTA),
                () -> assertEquals(2, again.getLapses()),

                () -> assertEquals(5, hard.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(5), hard.getDueDate().orElseThrow()),
                () -> assertEquals(3, hard.getRepetitions()),
                () -> assertEquals(2.35, hard.getEaseFactor(), DELTA),

                () -> assertEquals(7, good.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(7), good.getDueDate().orElseThrow()),

                () -> assertEquals(8, easy.getIntervalDays()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(8), easy.getDueDate().orElseThrow()),
                () -> assertFalse(easy.getDueDate().orElseThrow().isAfter(examEve)));
    }

    /**
     * Verifies the tight deadline boundary (2 days until exam, 1 preparation day)
     * ensuring positive intervals advance by 1 day onto the exam eve.
     *
     * <p>Requirements: REQ-14.</p>
     */
    @Test
    @DisplayName("REQ-14: With one preparation day left, positive reviews clamp to exam eve without looping at 0")
    void scheduleWithSinglePreparationDayClampsPositiveIntervalsToOneDay() throws ValidationException {
        LocalDate examDeadline = LOGICAL_TODAY.plusDays(2);
        LocalDate examEve = examDeadline.minusDays(1);
        ExamModeScheduler scheduler = new ExamModeScheduler(baseScheduler, examDeadline);

        ReviewProgress initialAgain = scheduler.schedule(ReviewProgress.initial(), ReviewRating.AGAIN, LOGICAL_TODAY);
        ReviewProgress initialHard = scheduler.schedule(ReviewProgress.initial(), ReviewRating.HARD, LOGICAL_TODAY);
        ReviewProgress initialGood = scheduler.schedule(ReviewProgress.initial(), ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress initialEasy = scheduler.schedule(ReviewProgress.initial(), ReviewRating.EASY, LOGICAL_TODAY);
        ReviewProgress matureGood = scheduler.schedule(new ReviewProgress(5, 100, 2.5, LOGICAL_TODAY, 0),
                ReviewRating.GOOD, LOGICAL_TODAY);

        assertAll(
                () -> assertEquals(0, initialAgain.getIntervalDays()),
                () -> assertEquals(1, initialHard.getIntervalDays()),
                () -> assertEquals(examEve, initialHard.getDueDate().orElseThrow()),
                () -> assertEquals(1, initialGood.getIntervalDays()),
                () -> assertEquals(examEve, initialGood.getDueDate().orElseThrow()),
                () -> assertEquals(1, initialEasy.getIntervalDays()),
                () -> assertEquals(examEve, initialEasy.getDueDate().orElseThrow()),
                () -> assertEquals(1, matureGood.getIntervalDays()),
                () -> assertEquals(examEve, matureGood.getDueDate().orElseThrow()));
    }

    /**
     * Verifies that distant exam deadlines leave small initial intervals
     * practically uncompressed.
     *
     * <p>Requirements: REQ-14.</p>
     */
    @Test
    @DisplayName("REQ-14: Distant exam deadline preserves small initial interval")
    void scheduleWithDistantDeadlinePreservesShortInterval() throws ValidationException {
        ExamModeScheduler scheduler = new ExamModeScheduler(baseScheduler, LOGICAL_TODAY.plusYears(10));

        ReviewProgress good = scheduler.schedule(ReviewProgress.initial(), ReviewRating.GOOD, LOGICAL_TODAY);

        assertEquals(2, good.getIntervalDays());
        assertEquals(LOGICAL_TODAY.plusDays(2), good.getDueDate().orElseThrow());
    }

    /**
     * Verifies transparent delegation to the base strategy on exam eve, exam day,
     * and past deadlines so positive ratings never produce 0-day loops.
     *
     * <p>Requirements: REQ-14.</p>
     */
    @Test
    @DisplayName("REQ-14: Delegates transparently from exam eve onward (eve, exam day, past deadline)")
    void scheduleFromExamEveOnwardDelegatesWithoutCompression() throws ValidationException {
        LocalDate[] nonCompressedDeadlines = {
                LOGICAL_TODAY.plusDays(1),
                LOGICAL_TODAY,
                LOGICAL_TODAY.minusDays(4)
        };
        ReviewProgress reviewCard = new ReviewProgress(2, 10, 2.5, LOGICAL_TODAY, 1);

        for (LocalDate deadline : nonCompressedDeadlines) {
            ExamModeScheduler scheduler = new ExamModeScheduler(baseScheduler, deadline);
            for (ReviewRating rating : ReviewRating.values()) {
                ReviewProgress expectedInitial = baseScheduler.schedule(ReviewProgress.initial(), rating,
                        LOGICAL_TODAY);
                ReviewProgress actualInitial = scheduler.schedule(ReviewProgress.initial(), rating, LOGICAL_TODAY);
                ReviewProgress expectedReview = baseScheduler.schedule(reviewCard, rating, LOGICAL_TODAY);
                ReviewProgress actualReview = scheduler.schedule(reviewCard, rating, LOGICAL_TODAY);

                assertEquals(expectedInitial, actualInitial);
                assertEquals(expectedReview, actualReview);
                if (rating != ReviewRating.AGAIN) {
                    assertTrue(actualInitial.getIntervalDays() >= 1);
                    assertTrue(actualReview.getIntervalDays() >= 1);
                }
            }
        }
    }

    /**
     * Verifies that compression delegates to the injected strategy and preserves
     * its repetitions, ease factor, and lapses deterministically.
     *
     * <p>Requirements: REQ-14.</p>
     */
    @Test
    @DisplayName("REQ-14: Delegates calculation to injected strategy and preserves non-interval fields")
    void scheduleUsesInjectedDelegateAndIsPureDeterministic() throws ValidationException {
        SchedulingStrategy customDelegate = (_, _, today) -> new ReviewProgress(4, 20, 2.75, today.plusDays(20), 2);
        ExamModeScheduler scheduler = new ExamModeScheduler(customDelegate, LOGICAL_TODAY.plusDays(6));
        ReviewProgress input = new ReviewProgress(3, 8, 2.4, LOGICAL_TODAY, 2);

        ReviewProgress first = scheduler.schedule(input, ReviewRating.GOOD, LOGICAL_TODAY);
        ReviewProgress second = scheduler.schedule(input, ReviewRating.GOOD, LOGICAL_TODAY);

        assertAll(
                () -> assertNotSame(input, first),
                () -> assertEquals(first, second),
                () -> assertEquals(4, first.getRepetitions()),
                () -> assertEquals(4, first.getIntervalDays()),
                () -> assertEquals(2.75, first.getEaseFactor(), DELTA),
                () -> assertEquals(2, first.getLapses()),
                () -> assertEquals(LOGICAL_TODAY.plusDays(4), first.getDueDate().orElseThrow()));
    }

    /**
     * Verifies that null arguments passed to schedule throw
     * {@link NullPointerException}.
     *
     * <p>Requirements: REQ-14.</p>
     */
    @Test
    @DisplayName("REQ-14: Null arguments in schedule throw NullPointerException")
    void scheduleRejectsNullArguments() throws ValidationException {
        ExamModeScheduler scheduler = new ExamModeScheduler(baseScheduler, LOGICAL_TODAY.plusDays(5));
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