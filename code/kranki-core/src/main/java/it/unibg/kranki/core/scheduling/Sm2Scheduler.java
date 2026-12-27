package it.unibg.kranki.core.scheduling;

import java.time.LocalDate;
import java.util.Objects;

import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Deterministic, stateless implementation of {@link SchedulingStrategy} based
 * on an Anki-inspired SM-2 spaced-repetition algorithm.
 *
 * <p>
 * This scheduler operates exclusively at day-level granularity relative to the
 * supplied logical study date, ignores overdue delays, and always produces a
 * new immutable scheduled {@link ReviewProgress} instance (whose
 * {@link ReviewProgress#isNew()} method returns {@code false}).
 * </p>
 *
 * <p>
 * Scheduling behavior is divided into two phases:
 * </p>
 * <ul>
 * <li><strong>Initial / same-day re-queue phase</strong> (cards where
 * {@link ReviewProgress#isNew()} is {@code true} or
 * {@link ReviewProgress#getIntervalDays()} is {@code 0}): assigns fixed
 * intervals of {@code 0}, {@code 1}, {@code 2}, and {@code 4} days for
 * {@link ReviewRating#AGAIN}, {@link ReviewRating#HARD},
 * {@link ReviewRating#GOOD}, and {@link ReviewRating#EASY} respectively,
 * leaving {@code easeFactor} and {@code lapses} unchanged to prevent premature
 * ease penalties.</li>
 * <li><strong>Review phase</strong> (cards with {@code intervalDays >= 1}):
 * updates {@code easeFactor} using fixed deltas ({@code -0.20} on
 * {@code AGAIN}, {@code -0.15} on {@code HARD}, {@code 0.0} on {@code GOOD},
 * and {@code +0.15} on {@code EASY}), rounded to four decimal places and
 * floored at {@code 1.3}. Rating {@code AGAIN} resets {@code repetitions} to
 * {@code 0}, increments {@code lapses}, and schedules a same-day review
 * ({@code 0} days). Positive ratings increment {@code repetitions} and compute
 * intervals using the current effective ease ({@code 1.2} for {@code HARD},
 * {@code effectiveEase} for {@code GOOD}, and {@code effectiveEase * 1.3} for
 * {@code EASY}), enforcing strict ascending separation across buttons and
 * capping intervals at {@code 36,500} days.</li>
 * </ul>
 * 
 * <p>
 * Requirements: REQ-13.
 * </p>
 */
public final class Sm2Scheduler implements SchedulingStrategy {

    private static final double MIN_EASE_FACTOR = 1.3;
    private static final int MAX_INTERVAL_DAYS = 36_500;
    private static final double EASE_PRECISION_SCALE = 10_000.0;

    private static final int REQUEUE_INTERVAL_DAYS = 0;
    private static final int INITIAL_HARD_INTERVAL_DAYS = 1;
    private static final int INITIAL_GOOD_INTERVAL_DAYS = 2;
    private static final int INITIAL_EASY_INTERVAL_DAYS = 4;

    private static final double HARD_INTERVAL_MULTIPLIER = 1.2;
    private static final double EASY_BONUS_MULTIPLIER = 1.3;

    private static final double AGAIN_EASE_DELTA = -0.20;
    private static final double HARD_EASE_DELTA = -0.15;
    private static final double GOOD_EASE_DELTA = 0.0;
    private static final double EASY_EASE_DELTA = 0.15;

    /**
     * Creates a stateless SM-2 scheduler with standard Anki-inspired parameters.
     */
    public Sm2Scheduler() {
        // Stateless strategy: all scheduling parameters are class constants.
    }

    @Override
    public ReviewProgress schedule(ReviewProgress current, ReviewRating rating, LocalDate logicalToday) {
        Objects.requireNonNull(current, "current must not be null");
        Objects.requireNonNull(rating, "rating must not be null");
        Objects.requireNonNull(logicalToday, "logicalToday must not be null");

        if (current.isNew() || current.getIntervalDays() == 0) {
            return scheduleInitialPhase(current, rating, logicalToday);
        }
        return scheduleReviewPhase(current, rating, logicalToday);
    }

    private static ReviewProgress scheduleInitialPhase(ReviewProgress current, ReviewRating rating,
            LocalDate logicalToday) {
        int nextInterval = switch (rating) {
        case AGAIN -> REQUEUE_INTERVAL_DAYS;
        case HARD -> INITIAL_HARD_INTERVAL_DAYS;
        case GOOD -> INITIAL_GOOD_INTERVAL_DAYS;
        case EASY -> INITIAL_EASY_INTERVAL_DAYS;
        };
        int nextRepetitions = rating == ReviewRating.AGAIN ? 0 : 1;
        return buildProgress(nextRepetitions, nextInterval, current.getEaseFactor(), current.getLapses(), logicalToday);
    }

    private static ReviewProgress scheduleReviewPhase(ReviewProgress current, ReviewRating rating,
            LocalDate logicalToday) {
        double nextEase = updateEaseFactor(current.getEaseFactor(), rating);
        if (rating == ReviewRating.AGAIN) {
            return buildProgress(0, REQUEUE_INTERVAL_DAYS, nextEase, current.getLapses() + 1, logicalToday);
        }
        int nextRepetitions = current.getRepetitions() + 1;
        int nextInterval = computePositiveReviewInterval(current.getIntervalDays(), current.getEaseFactor(), rating);
        return buildProgress(nextRepetitions, nextInterval, nextEase, current.getLapses(), logicalToday);
    }

    private static int computePositiveReviewInterval(int currentInterval, double currentEase, ReviewRating rating) {
        double effectiveEase = Math.max(MIN_EASE_FACTOR, currentEase);
        long hardInterval = Math.max((long) currentInterval + 1L,
                Math.round(currentInterval * HARD_INTERVAL_MULTIPLIER));
        long goodInterval = Math.max(hardInterval + 1L, Math.round(currentInterval * effectiveEase));
        long easyInterval = Math.max(goodInterval + 1L,
                Math.round(currentInterval * effectiveEase * EASY_BONUS_MULTIPLIER));

        if (rating == ReviewRating.HARD) {
            return Math.clamp(hardInterval, 1, MAX_INTERVAL_DAYS);
        }
        if (rating == ReviewRating.GOOD) {
            return Math.clamp(goodInterval, 1, MAX_INTERVAL_DAYS);
        }
        return Math.clamp(easyInterval, 1, MAX_INTERVAL_DAYS);
    }

    private static double updateEaseFactor(double currentEase, ReviewRating rating) {
        double delta = switch (rating) {
        case AGAIN -> AGAIN_EASE_DELTA;
        case HARD -> HARD_EASE_DELTA;
        case GOOD -> GOOD_EASE_DELTA;
        case EASY -> EASY_EASE_DELTA;
        };
        double updated = Math.round((currentEase + delta) * EASE_PRECISION_SCALE) / EASE_PRECISION_SCALE;
        return Math.max(MIN_EASE_FACTOR, updated);
    }

    private static ReviewProgress buildProgress(int repetitions, int intervalDays, double easeFactor, int lapses,
            LocalDate logicalToday) {
        LocalDate nextDueDate = logicalToday.plusDays(intervalDays);
        return new ReviewProgress(repetitions, intervalDays, easeFactor, nextDueDate, lapses);
    }
}
