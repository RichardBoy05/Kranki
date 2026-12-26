package it.unibg.kranki.core.observer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link WorkspaceNotifier} subscription management, event
 * broadcasting, and fault isolation.
 */
class WorkspaceNotifierTest {

    /**
     * Verifies that subscribed observers receive events and duplicate registrations
     * of the same observer instance are ignored.
     */
    @Test
    void notifiesSubscribedObserversWithoutDuplicates() {
        WorkspaceNotifier notifier = new WorkspaceNotifier();
        List<WorkspaceEvent> firstReceived = new ArrayList<>();
        List<WorkspaceEvent> secondReceived = new ArrayList<>();

        WorkspaceObserver first = firstReceived::add;
        WorkspaceObserver second = secondReceived::add;

        notifier.addObserver(first);
        notifier.addObserver(first);
        notifier.addObserver(second);

        WorkspaceEvent event = new WorkspaceEvent(WorkspaceEventType.DECKS_CHANGED, "deck-1");
        notifier.notifyObservers(event);

        assertEquals(List.of(event), firstReceived);
        assertEquals(List.of(event), secondReceived);
    }

    /**
     * Verifies that unsubscribed observers stop receiving notifications and that
     * removing a non-subscribed observer is a safe no-op.
     */
    @Test
    void removeObserverStopsNotificationsAndIsIdempotent() {
        WorkspaceNotifier notifier = new WorkspaceNotifier();
        List<WorkspaceEvent> received = new ArrayList<>();
        WorkspaceObserver observer = received::add;

        notifier.addObserver(observer);
        notifier.removeObserver(observer);
        assertDoesNotThrow(() -> notifier.removeObserver(observer));

        notifier.notifyObservers(WorkspaceEventType.WORKSPACE_SYNCED);
        assertEquals(List.of(), received);
    }

    /**
     * Verifies that convenience overloads broadcast global and deck-scoped events
     * properly and safely handle an empty observer list.
     */
    @Test
    void convenienceOverloadsBroadcastExpectedEvents() {
        WorkspaceNotifier notifier = new WorkspaceNotifier();
        assertDoesNotThrow(() -> notifier.notifyObservers(WorkspaceEventType.WORKSPACE_SYNCED));

        List<WorkspaceEvent> received = new ArrayList<>();
        notifier.addObserver(received::add);

        notifier.notifyObservers(WorkspaceEventType.PREFERENCES_CHANGED);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, "deck-42");

        assertEquals(2, received.size());
        assertEquals(WorkspaceEventType.PREFERENCES_CHANGED, received.get(0).type());
        assertNull(received.get(0).deckId());
        assertEquals(WorkspaceEventType.CARDS_CHANGED, received.get(1).type());
        assertEquals("deck-42", received.get(1).deckId());
    }

    /**
     * Verifies that a runtime exception thrown by one observer does not propagate
     * to the publisher or prevent remaining observers from receiving the event.
     */
    @Test
    void isolatesRuntimeExceptionFromFailingObserver() {
        WorkspaceNotifier notifier = new WorkspaceNotifier();
        List<WorkspaceEvent> healthyReceived = new ArrayList<>();

        notifier.addObserver(_ -> {
            throw new IllegalStateException("Simulated observer failure");
        });
        notifier.addObserver(healthyReceived::add);

        WorkspaceEvent event = new WorkspaceEvent(WorkspaceEventType.DECKS_CHANGED, "deck-7");
        assertDoesNotThrow(() -> notifier.notifyObservers(event));
        assertEquals(List.of(event), healthyReceived);
    }

    /**
     * Verifies that {@code null} observers and events are rejected.
     */
    @Test
    void rejectsNullArguments() {
        WorkspaceNotifier notifier = new WorkspaceNotifier();

        assertThrows(NullPointerException.class, () -> notifier.addObserver(null));
        assertThrows(NullPointerException.class, () -> notifier.removeObserver(null));
        assertThrows(NullPointerException.class, () -> notifier.notifyObservers((WorkspaceEvent) null));
        assertThrows(NullPointerException.class, () -> notifier.notifyObservers((WorkspaceEventType) null));
    }
}