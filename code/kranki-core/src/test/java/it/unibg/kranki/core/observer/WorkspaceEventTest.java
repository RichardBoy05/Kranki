package it.unibg.kranki.core.observer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link WorkspaceEvent} invariants and deck-scope matching.
 */
class WorkspaceEventTest {

    /**
     * Verifies valid construction of both deck-scoped and global workspace events.
     */
    @Test
    void acceptsDeckScopedAndGlobalEvents() {
        WorkspaceEvent deckScoped = new WorkspaceEvent(WorkspaceEventType.DECKS_CHANGED, "deck-1");
        WorkspaceEvent cardsGlobal = new WorkspaceEvent(WorkspaceEventType.CARDS_CHANGED, null);
        WorkspaceEvent prefsChanged = new WorkspaceEvent(WorkspaceEventType.PREFERENCES_CHANGED, null);
        WorkspaceEvent synced = new WorkspaceEvent(WorkspaceEventType.WORKSPACE_SYNCED, null);

        assertEquals(WorkspaceEventType.DECKS_CHANGED, deckScoped.type());
        assertEquals("deck-1", deckScoped.deckId());
        assertNull(cardsGlobal.deckId());
        assertEquals(WorkspaceEventType.PREFERENCES_CHANGED, prefsChanged.type());
        assertEquals(WorkspaceEventType.WORKSPACE_SYNCED, synced.type());
    }

    /**
     * Verifies that a {@code null} event type is rejected.
     */
    @Test
    void rejectsNullEventType() {
        assertThrows(NullPointerException.class, () -> new WorkspaceEvent(null, "deck-1"));
    }

    /**
     * Verifies that empty or whitespace-only deck identifiers are rejected.
     */
    @Test
    void rejectsBlankDeckId() {
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceEvent(WorkspaceEventType.DECKS_CHANGED, ""));
        assertThrows(IllegalArgumentException.class, () -> new WorkspaceEvent(WorkspaceEventType.CARDS_CHANGED, "   "));
    }

    /**
     * Verifies that global event types cannot specify a deck identifier.
     */
    @Test
    void rejectsDeckIdForGlobalEventTypes() {
        assertThrows(IllegalArgumentException.class,
                () -> new WorkspaceEvent(WorkspaceEventType.PREFERENCES_CHANGED, "deck-1"));
        assertThrows(IllegalArgumentException.class,
                () -> new WorkspaceEvent(WorkspaceEventType.WORKSPACE_SYNCED, "deck-1"));
    }

    /**
     * Verifies deck-relevance filtering across global events, unfiltered observers,
     * matching deck IDs, and unrelated deck IDs.
     */
    @Test
    void affectsDeckEvaluatesGlobalNullAndMatchingDeckIds() {
        WorkspaceEvent globalEvent = new WorkspaceEvent(WorkspaceEventType.WORKSPACE_SYNCED, null);
        WorkspaceEvent deckEvent = new WorkspaceEvent(WorkspaceEventType.CARDS_CHANGED, "deck-1");

        assertTrue(globalEvent.affectsDeck("deck-1"));
        assertTrue(globalEvent.affectsDeck(null));

        assertTrue(deckEvent.affectsDeck("deck-1"));
        assertTrue(deckEvent.affectsDeck(null));
        assertFalse(deckEvent.affectsDeck("deck-2"));
    }
}