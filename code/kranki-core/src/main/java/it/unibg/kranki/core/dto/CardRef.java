package it.unibg.kranki.core.dto;

import java.util.Objects;

/**
 * Immutable lightweight pointer identifying a specific flashcard within its
 * owning deck, used to pass single or multi-card batch selections to
 * application services.
 *
 * <p>
 * Requirements: REQ-08, REQ-17.
 * </p>
 *
 * @param deckId owning deck identifier (normalized via {@link String#strip()})
 * @param cardId target flashcard identifier (normalized via
 *               {@link String#strip()})
 */
public record CardRef(String deckId, String cardId) {

    /**
     * Validates and normalizes identifier invariants upon construction.
     */
    public CardRef {
        deckId = requireNonBlank(deckId, "Deck id");
        cardId = requireNonBlank(cardId, "Card id");
    }

    /**
     * Validates that the supplied identifier is neither {@code null} nor blank and
     * trims surrounding whitespace.
     *
     * @param value     raw identifier string
     * @param fieldName descriptive field name for exception messages
     * @return stripped non-blank identifier
     */
    private static String requireNonBlank(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.strip();
    }
}
