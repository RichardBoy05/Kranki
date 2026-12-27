package it.unibg.kranki.core.types;

/**
 * Represents the synchronization state of the local workspace relative to the
 * remote cloud repository.
 *
 * <p>
 * Requirements: REQ-02.
 * </p>
 */
public enum SyncStatus {

    /** All local workspace data matches the remote repository. */
    SYNCED,

    /** Local changes exist that have not yet been synchronized remotely. */
    PENDING_CHANGES,

    /** A situation involving a conflict (for future implementations). */
    CONFLICT
}
