package it.unibg.kranki.core.types;

/**
 * Enumerates the supported flashcard structures in the domain model.
 */
public enum CardType {
    /** Standard front-to-back flashcard. */
    BASIC,
    /** Bidirectional flashcard generating two linked front/back twin cards. */
    REVERSED
}
