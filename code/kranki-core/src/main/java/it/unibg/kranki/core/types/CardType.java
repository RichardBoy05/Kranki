package it.unibg.kranki.core.types;

/**
 * Enumerates the supported flashcard structures in the domain model.
 *
 * <p>
 * Requirements: REQ-07, REQ-11.
 * </p>
 */
public enum CardType {
    /** Standard front-to-back flashcard. Requirements: REQ-07. */
    BASIC,
    /**
     * Bidirectional flashcard generating two linked front/back twin cards.
     * Requirements: REQ-11.
     */
    REVERSED
}
