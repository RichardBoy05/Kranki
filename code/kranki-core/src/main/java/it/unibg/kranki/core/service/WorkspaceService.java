package it.unibg.kranki.core.service;

import java.util.Objects;

import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.observer.WorkspaceObserver;

/**
 * Application service facade exposing workspace-wide operations and observer
 * subscription management to UI views.
 */
public class WorkspaceService {

    private final WorkspaceNotifier notifier;

    /**
     * Creates a workspace service backed by the shared workspace notifier.
     *
     * @param notifier shared event broadcaster for workspace mutations
     */
    public WorkspaceService(WorkspaceNotifier notifier) {
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
    }

    /**
     * Registers a UI observer to receive pull-based notifications when workspace
     * state changes.
     *
     * @param observer observer instance to subscribe (must not be {@code null})
     */
    public void addObserver(WorkspaceObserver observer) {
        notifier.addObserver(observer);
    }

    /**
     * Unregisters a previously subscribed workspace observer.
     *
     * @param observer observer instance to remove (must not be {@code null})
     */
    public void removeObserver(WorkspaceObserver observer) {
        notifier.removeObserver(observer);
    }
}
