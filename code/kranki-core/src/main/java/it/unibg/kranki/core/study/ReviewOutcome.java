package it.unibg.kranki.core.study;

import java.util.Objects;

import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Immutable summary returned after rating a flashcard in a
 * {@link StudySession}, providing scheduling and timing data for service
 * orchestration and statistics tracking.
 *
 * <p>
 * Requirements: REQ-16, REQ-21.
 * </p>
 *
 * @param cardId           unique identifier of the reviewed flashcard
 * @param rating           rating assigned by the user
 * @param wasNew           {@code true} if the card was unstudied before this
 *                         review
 * @param requeued         {@code true} if the card was placed back at the end
 *                         of the session queue (for {@link ReviewRating#AGAIN})
 * @param updatedProgress  new scheduling state applied to the flashcard
 * @param elapsedMillis    active study time spent on this attempt in
 *                         milliseconds
 * @param sessionCompleted {@code true} if no more cards remain in the session
 *                         queue after this review
 */
public record ReviewOutcome(String cardId, ReviewRating rating, boolean wasNew, boolean requeued,
        ReviewProgress updatedProgress, long elapsedMillis, boolean sessionCompleted) {

    /**
     * Validates outcome invariants upon construction.
     */
    public ReviewOutcome {
        if (cardId == null || cardId.isBlank()) {
            throw new IllegalArgumentException("cardId must not be null or blank");
        }
        Objects.requireNonNull(rating, "rating must not be null");
        Objects.requireNonNull(updatedProgress, "updatedProgress must not be null");
        if (elapsedMillis < 0) {
            throw new IllegalArgumentException("elapsedMillis must not be negative, got: " + elapsedMillis);
        }
    }
}
