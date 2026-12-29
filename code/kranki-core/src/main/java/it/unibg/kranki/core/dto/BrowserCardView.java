package it.unibg.kranki.core.dto;

import java.time.LocalDate;
import java.util.Objects;

import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardStatus;

/**
 * Immutable projection of a flashcard displayed in the browser table and
 * read-only preview panel, composing {@link CardSummary} to avoid duplicating
 * core content fields and validation.
 *
 * <p>
 * Requirements: REQ-08, REQ-17.
 * </p>
 *
 * @param card         base content projection (id, deckId, type, front, back,
 *                     tags)
 * @param deckName     display name of the owning deck
 * @param deckArchived {@code true} if the owning deck is currently archived
 * @param status       effective {@link CardStatus} evaluated on the current
 *                     logical study date
 * @param flag         visual {@link CardFlag} assigned to the flashcard
 * @param dueDate      scheduled due date, or {@code null} if the card has never
 *                     been studied yet
 * @param intervalDays current scheduling interval in days ({@code >= 0})
 * @param repetitions  consecutive successful repetitions ({@code >= 0})
 * @param lapses       cumulative forgotten reviews / lapses ({@code >= 0})
 * @param easeFactor   current SM-2 ease factor (finite and {@code > 0})
 */
public record BrowserCardView(CardSummary card, String deckName, boolean deckArchived, CardStatus status, CardFlag flag,
        LocalDate dueDate, int intervalDays, int repetitions, int lapses, double easeFactor) {

    /**
     * Validates browser card projection invariants upon construction.
     */
    public BrowserCardView {
        Objects.requireNonNull(card, "Card summary must not be null");
        Objects.requireNonNull(deckName, "Deck name must not be null");
        if (deckName.isBlank()) {
            throw new IllegalArgumentException("Deck name must not be blank");
        }
        Objects.requireNonNull(status, "Card status must not be null");
        Objects.requireNonNull(flag, "Card flag must not be null");
        if (intervalDays < 0 || repetitions < 0 || lapses < 0) {
            throw new IllegalArgumentException("Scheduling counters must not be negative");
        }
        if (!Double.isFinite(easeFactor) || easeFactor <= 0.0) {
            throw new IllegalArgumentException("Ease factor must be finite and > 0, got: " + easeFactor);
        }
    }

    /**
     * Indicates whether this flashcard has never been studied yet.
     *
     * @return {@code true} if {@code dueDate} is {@code null}, {@code false}
     *         otherwise
     */
    public boolean isNew() {
        return dueDate == null;
    }
}
