package it.unibg.kranki.core.observer;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Thread-safe subject managing {@link WorkspaceObserver} subscriptions and
 * broadcasting workspace state changes.
 *
 * <p>
 * Designed to be instantiated once at application bootstrap and injected into
 * application services that register observers or publish domain mutations.
 */
public class WorkspaceNotifier {

    private static final Logger LOG = LogManager.getLogger(WorkspaceNotifier.class);

    private final CopyOnWriteArrayList<WorkspaceObserver> observers = new CopyOnWriteArrayList<>();

    /**
     * Creates an empty workspace notifier with no initial observers.
     */
    public WorkspaceNotifier() {
        // Initialized with an empty observer list
    }

    /**
     * Registers an observer if not already subscribed.
     *
     * @param observer observer to register (must not be {@code null})
     */
    public void addObserver(WorkspaceObserver observer) {
        Objects.requireNonNull(observer, "Observer must not be null");
        if (observers.addIfAbsent(observer)) {
            LOG.debug("Registered workspace observer: {}", observer.getClass().getSimpleName());
        }
    }

    /**
     * Unregisters a previously registered observer. No-op if the observer is not
     * currently subscribed.
     *
     * @param observer observer to remove (must not be {@code null})
     */
    public void removeObserver(WorkspaceObserver observer) {
        Objects.requireNonNull(observer, "Observer must not be null");
        if (observers.remove(observer)) {
            LOG.debug("Unregistered workspace observer: {}", observer.getClass().getSimpleName());
        }
    }

    /**
     * Notifies all currently registered observers of the given event, isolating any
     * unexpected runtime exception thrown by an individual observer so that
     * remaining observers and the publishing service are not disrupted.
     *
     * @param event workspace change event to broadcast (must not be {@code null})
     */
    public void notifyObservers(WorkspaceEvent event) {
        Objects.requireNonNull(event, "Workspace event must not be null");
        if (observers.isEmpty()) {
            return;
        }
        LOG.debug("Notifying {} observer(s) of {}", observers.size(), event);
        for (WorkspaceObserver observer : observers) {
            try {
                observer.onWorkspaceChanged(event);
            } catch (RuntimeException e) {
                LOG.error("Observer {} failed to handle workspace event {}", observer.getClass().getSimpleName(), event,
                        e);
            }
        }
    }

    /**
     * Convenience overload for services emitting global or multi-deck events
     * without a specific deck identifier, avoiding repeated explicit
     * {@code new WorkspaceEvent(type, null)} instantiations across services.
     *
     * @param type category of the workspace change (must not be {@code null})
     */
    public void notifyObservers(WorkspaceEventType type) {
        notifyObservers(new WorkspaceEvent(type, null));
    }

    /**
     * Convenience overload for services emitting deck-scoped events without
     * manually instantiating {@link WorkspaceEvent} at every service call site.
     *
     * @param type   category of the workspace change (must not be {@code null})
     * @param deckId affected deck identifier, or {@code null} for global/multi-deck
     *               events
     */
    public void notifyObservers(WorkspaceEventType type, String deckId) {
        notifyObservers(new WorkspaceEvent(type, deckId));
    }
}
