package it.unibg.kranki.core.dto;

import java.util.List;
import java.util.Objects;

import it.unibg.kranki.core.types.CardType;

/**
 * Immutable summary projection of a flashcard exposed to UI views for editing
 * and browsing.
 *
 * <p>
 * Requirements: REQ-07, REQ-08, REQ-11, REQ-17.
 * </p>
 *
 * @param id     unique flashcard identifier
 * @param deckId identifier of the owning deck
 * @param type   flashcard model ({@link CardType#BASIC} or
 *               {@link CardType#REVERSED})
 * @param front  raw Markdown/LaTeX front text
 * @param back   raw Markdown/LaTeX back text (never {@code null})
 * @param tags   immutable ordered list of associated tags
 */
public record CardSummary(String id, String deckId, CardType type, String front, String back, List<String> tags) {

    /**
     * Validates and normalizes flashcard projection invariants upon construction.
     */
    public CardSummary {
        Objects.requireNonNull(id, "Card id must not be null");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Card id must not be blank");
        }
        Objects.requireNonNull(deckId, "Deck id must not be null");
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
        Objects.requireNonNull(type, "Card type must not be null");
        Objects.requireNonNull(front, "Card front must not be null");
        back = back == null ? "" : back;
        tags = tags == null ? List.of() : List.copyOf(tags);
    }
}
