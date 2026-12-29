package it.unibg.kranki.core.observer;

/**
 * Enumerates workspace state change categories emitted to registered observers
 * ({@link WorkspaceObserver}).
 *
 * <p>
 * Constants represent pure domain change semantics without presentation
 * details, enabling active views to filter and pull updated data selectively.
 */
public enum WorkspaceEventType {

    /**
     * One or more decks were created, renamed, deleted, archived, restored,
     * configured, or imported.
     *
     * <p>
     * Requirements: REQ-04, REQ-06, REQ-14, REQ-19.
     * </p>
     */
    DECKS_CHANGED,

    /**
     * One or more flashcards were created, edited, deleted, or updated in status or
     * metadata (including bulk operations across decks).
     *
     * <p>
     * Requirements: REQ-07, REQ-11, REQ-17, REQ-20.
     * </p>
     */
    CARDS_CHANGED,

    /**
     * Global workspace preferences affecting study scheduling or display (such as
     * rollover hour or auto-bury settings) were updated.
     *
     * <p>
     * Requirements: REQ-20.
     * </p>
     */
    PREFERENCES_CHANGED,

    /**
     * Remote synchronization or synchronization conflict resolution completed and
     * updated local workspace data.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    WORKSPACE_SYNCED
}
