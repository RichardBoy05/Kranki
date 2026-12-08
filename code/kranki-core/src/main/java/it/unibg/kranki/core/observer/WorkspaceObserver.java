package it.unibg.kranki.core.observer;

/**
 * Observer contract for receiving notifications when workspace data changes.
 *
 * <p>
 * Follows a pull-based model: notifications inform registered observers about
 * the category and optional deck scope of a completed mutation, leaving
 * observers responsible for querying updated DTOs from application services as
 * needed.
 */
@FunctionalInterface
public interface WorkspaceObserver {

    /**
     * Called after a workspace mutation and its local persistence have completed.
     *
     * <p>
     * Implementations must not assume a specific calling thread (notifications may
     * arrive from background synchronization tasks as well as the main UI thread)
     * and should handle their own UI thread marshalling without propagating
     * exceptions back to the notifier.
     *
     * @param event immutable event describing the completed change (never
     *              {@code null})
     */
    void onWorkspaceChanged(WorkspaceEvent event);
}
