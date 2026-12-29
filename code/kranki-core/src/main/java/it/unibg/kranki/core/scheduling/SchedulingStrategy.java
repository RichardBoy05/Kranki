package it.unibg.kranki.core.scheduling;

import java.time.LocalDate;

import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Strategy contract for computing the next spaced-repetition scheduling state
 * of a flashcard.
 *
 * <p>
 * Implementations must be pure, deterministic, and free of side effects on the
 * input {@link ReviewProgress}, allowing callers to safely invoke
 * {@link #schedule(ReviewProgress, ReviewRating, LocalDate)} multiple times to
 * generate interval previews before committing a review.
 * </p>
 * 
 * <p>
 * Requirements: REQ-13, REQ-14.
 * </p>
 */
@FunctionalInterface
public interface SchedulingStrategy {

    /**
     * Computes the updated scheduling progress for a flashcard after a review.
     *
     * @param current      current scheduling state of the flashcard (must not be
     *                     {@code null})
     * @param rating       recall rating assigned by the user (must not be
     *                     {@code null})
     * @param logicalToday current logical study date adjusted for day rollover
     *                     (must not be {@code null})
     * @return a new {@link ReviewProgress} instance reflecting the next scheduled
     *         state
     * @throws NullPointerException if {@code current}, {@code rating}, or
     *                              {@code logicalToday} is {@code null}
     */
    ReviewProgress schedule(ReviewProgress current, ReviewRating rating, LocalDate logicalToday);
}
