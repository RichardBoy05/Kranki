package it.unibg.kranki.core.dto;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable summary projection of a deck displayed in workspace overviews.
 *
 * <p>
 * Requirements: REQ-06, REQ-14, REQ-19.
 * </p>
 *
 * @param id           unique deck identifier
 * @param name         deck display name
 * @param newCount     number of new flashcards available today under deck
 *                     limits
 * @param dueCount     number of review flashcards due today
 * @param totalCount   total number of flashcards contained in the deck
 * @param examDeadline optional Exam Mode deadline date, or {@code null} if
 *                     inactive
 * @param archived     whether the deck is currently archived
 */
public record DeckSummary(String id, String name, int newCount, int dueCount, int totalCount, LocalDate examDeadline,
        boolean archived) {

    /**
     * Validates deck summary invariants upon construction.
     */
    public DeckSummary {
        Objects.requireNonNull(id, "Deck id must not be null");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
        Objects.requireNonNull(name, "Deck name must not be null");
        if (name.isBlank()) {
            throw new IllegalArgumentException("Deck name must not be blank");
        }
        if (newCount < 0 || dueCount < 0 || totalCount < 0) {
            throw new IllegalArgumentException("Card counts must not be negative");
        }
    }
}
