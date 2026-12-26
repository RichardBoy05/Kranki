package it.unibg.kranki.core.types;

/**
 * Represents the synchronization state of the local workspace relative to the
 * remote cloud repository.
 *
 * <p>Requirements: REQ-02, REQ-03.</p>
 */
public enum SyncStatus {

    /** All local workspace data matches the remote repository. */
    SYNCED,

    /** Local changes exist that have not yet been synchronized remotely. */
    PENDING_CHANGES,

    /**
     * Remote synchronization detected diverging local and remote versions requiring
     * manual conflict resolution.
     *
     * <p>Requirements: REQ-03.</p>
     */
    CONFLICT
}
