package it.unibg.kranki.core.study;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Objects;

import it.unibg.kranki.core.types.ReviewRating;

/**
 * Immutable scheduling preview for a single {@link ReviewRating} option on the
 * current flashcard.
 *
 * <p>
 * Requirements: REQ-13, REQ-16.
 * </p>
 *
 * @param rating       rating option represented by this preview (must not be
 *                     {@code null})
 * @param intervalDays scheduled interval in days ({@code >= 0})
 * @param dueDate      scheduled next due date (must not be {@code null})
 */
public record IntervalPreview(ReviewRating rating, int intervalDays, LocalDate dueDate) {

    /**
     * Validates preview invariants upon construction.
     */
    public IntervalPreview {
        Objects.requireNonNull(rating, "rating must not be null");
        if (intervalDays < 0) {
            throw new IllegalArgumentException("intervalDays must not be negative, got: " + intervalDays);
        }
        Objects.requireNonNull(dueDate, "dueDate must not be null");
    }

    /**
     * Converts {@link #intervalDays()} into a {@link Duration} (producing
     * {@link Duration#ZERO} when {@code intervalDays == 0}).
     *
     * @return non-negative interval {@link Duration}
     */
    public Duration toDuration() {
        return Duration.ofDays(intervalDays);
    }
}
