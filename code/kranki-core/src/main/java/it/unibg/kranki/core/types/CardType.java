package it.unibg.kranki.core.types;

/**
 * Supported flashcard structures in the domain model.
 */
public enum CardType {
    // Standard front-to-back flashcard.
    BASIC,
    // Bidirectional flashcard generating two linked front/back twin cards.
    REVERSED
}
