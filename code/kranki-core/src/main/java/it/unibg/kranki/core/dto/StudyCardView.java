package it.unibg.kranki.core.dto;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;

import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Immutable projection of the active flashcard and session state displayed by
 * the study session view.
 *
 * <p>
 * Requirements: REQ-13, REQ-14, REQ-16, REQ-17.
 * </p>
 *
 * @param cardId            unique identifier of the underlying flashcard
 * @param deckId            identifier of the owning deck
 * @param deckName          display name of the owning deck
 * @param examDeadline      optional Exam Mode deadline date, or {@code null} if
 *                          inactive
 * @param logicalToday      logical study date active for the session
 * @param question          raw Markdown/LaTeX content shown as the question
 *                          side
 * @param answer            raw Markdown/LaTeX content shown as the answer side
 *                          (never {@code null})
 * @param flag              visual flag currently assigned to the flashcard
 * @param newCard           {@code true} if the card belongs to the new-card
 *                          queue, {@code false} if it belongs to the due review
 *                          queue
 * @param remainingNewCount remaining new cards in the active session (including
 *                          this card if {@code newCard} is {@code true})
 * @param remainingDueCount remaining due cards in the active session (including
 *                          this card if {@code newCard} is {@code false})
 * @param intervalPreviews  immutable mapping from each {@link ReviewRating} to
 *                          its projected next review interval
 */
public record StudyCardView(String cardId, String deckId, String deckName, LocalDate examDeadline,
        LocalDate logicalToday, String question, String answer, CardFlag flag, boolean newCard, int remainingNewCount,
        int remainingDueCount, Map<ReviewRating, Duration> intervalPreviews) {

    /**
     * Validates and normalizes study card projection invariants upon construction.
     */
    public StudyCardView {
        Objects.requireNonNull(cardId, "Card id must not be null");
        if (cardId.isBlank()) {
            throw new IllegalArgumentException("Card id must not be blank");
        }
        Objects.requireNonNull(deckId, "Deck id must not be null");
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
        Objects.requireNonNull(deckName, "Deck name must not be null");
        if (deckName.isBlank()) {
            throw new IllegalArgumentException("Deck name must not be blank");
        }
        Objects.requireNonNull(logicalToday, "Logical today must not be null");
        Objects.requireNonNull(question, "Question content must not be null");
        answer = answer == null ? "" : answer;
        Objects.requireNonNull(flag, "Card flag must not be null");
        if (remainingNewCount < 0 || remainingDueCount < 0) {
            throw new IllegalArgumentException("Remaining card counts must not be negative");
        }
        Objects.requireNonNull(intervalPreviews, "Interval previews must not be null");
        for (ReviewRating rating : ReviewRating.values()) {
            Duration preview = intervalPreviews.get(rating);
            if (preview == null || preview.isNegative()) {
                throw new IllegalArgumentException("Missing or negative interval preview for " + rating);
            }
        }
        intervalPreviews = Map.copyOf(intervalPreviews);
    }
}
