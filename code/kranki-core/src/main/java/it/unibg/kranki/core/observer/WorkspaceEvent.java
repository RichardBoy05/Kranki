package it.unibg.kranki.core.observer;

import java.util.Objects;

/**
 * Immutable domain event describing a change in the workspace state.
 *
 * <p>
 * Global or multi-deck events use a {@code null} {@code deckId}, whereas
 * single-deck operations carry the identifier of the affected deck.
 *
 * @param type   category of the workspace change (must not be {@code null})
 * @param deckId affected deck identifier, or {@code null} for global/multi-deck
 *               events
 */
public record WorkspaceEvent(WorkspaceEventType type, String deckId) {

    /**
     * Validates event invariants upon construction.
     */
    public WorkspaceEvent {
        Objects.requireNonNull(type, "Event type must not be null");
        if (deckId != null) {
            if (deckId.isBlank()) {
                throw new IllegalArgumentException("Deck id must not be blank");
            }
            if (type == WorkspaceEventType.PREFERENCES_CHANGED || type == WorkspaceEventType.WORKSPACE_SYNCED) {
                throw new IllegalArgumentException("Global event type " + type + " must not specify a deck id");
            }
        }
    }

    /**
     * Checks whether this event is relevant to the given deck filter.
     *
     * <p>
     * Returns {@code true} if the event has global/multi-deck scope
     * ({@code deckId == null}), if no deck filter is active
     * ({@code targetDeckId == null}), or if both identifiers match.
     *
     * @param targetDeckId deck identifier currently displayed by an observer, or
     *                     {@code null} when observing all decks
     * @return {@code true} if the observer should react to this event
     */
    public boolean affectsDeck(String targetDeckId) {
        return deckId == null || targetDeckId == null || deckId.equals(targetDeckId);
    }
}
