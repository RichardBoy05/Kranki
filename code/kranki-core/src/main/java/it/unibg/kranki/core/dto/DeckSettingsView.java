package it.unibg.kranki.core.dto;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable projection of a deck's configurable settings and daily new-card
 * consumption displayed by the deck settings modal, composing
 * {@link DeckSummary} to avoid duplicating summary fields and validation.
 *
 * <p>
 * Requirements: REQ-19.
 * </p>
 *
 * @param deck                 summary projection of the deck (id, name, counts,
 *                             examDeadline, archived)
 * @param dailyNewCardsLimit   configured daily maximum of new flashcards, or
 *                             {@code null} when unlimited
 * @param newCardsStudiedToday number of new flashcards already studied on
 *                             {@code logicalToday} ({@code >= 0})
 * @param logicalToday         active logical study date snapshot
 */
public record DeckSettingsView(DeckSummary deck, Integer dailyNewCardsLimit, int newCardsStudiedToday,
        LocalDate logicalToday) {

    /**
     * Validates deck settings projection invariants upon construction.
     */
    public DeckSettingsView {
        Objects.requireNonNull(deck, "Deck summary must not be null");
        Objects.requireNonNull(logicalToday, "Logical today must not be null");
        if (dailyNewCardsLimit != null && dailyNewCardsLimit < 0) {
            throw new IllegalArgumentException(
                    "Daily new cards limit must not be negative, got: " + dailyNewCardsLimit);
        }
        if (newCardsStudiedToday < 0) {
            throw new IllegalArgumentException(
                    "New cards studied today must not be negative, got: " + newCardsStudiedToday);
        }
    }
}
