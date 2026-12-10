package it.unibg.kranki.core.service;

import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.types.SyncStatus;

/**
 * Application service facade managing remote synchronization, conflict
 * resolution, and public deck catalog sharing.
 *
 * <p>
 * Network-bound methods ({@link #synchronize()}, {@link #publishDeck(String)})
 * are blocking and should be invoked from a background thread by UI callers.
 */
public class SyncService {

    private static final Logger LOG = LogManager.getLogger(SyncService.class);
    private static final long TEST_NETWORK_DELAY_MS = 700L;

    private final WorkspaceNotifier notifier;
    private volatile SyncStatus currentStatus = SyncStatus.PENDING_CHANGES;

    /**
     * Creates a sync service publishing remote sync and catalog updates through the
     * shared workspace notifier.
     *
     * @param notifier shared workspace event broadcaster
     */
    public SyncService(WorkspaceNotifier notifier) {
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
    }

    /**
     * Returns the current synchronization status of the local workspace relative to
     * the cloud repository.
     *
     * @return current {@link SyncStatus}
     */
    public SyncStatus getSyncStatus() {
        return currentStatus;
    }

    /**
     * Synchronizes local workspace data with the remote repository. Emits
     * {@link WorkspaceEventType#WORKSPACE_SYNCED} when synchronization completes
     * without unresolved conflicts.
     *
     * @return resulting {@link SyncStatus} ({@link SyncStatus#SYNCED} on success,
     *         or {@link SyncStatus#CONFLICT} when manual resolution is required)
     * @throws SyncException    if network connectivity is unavailable or remote
     *                          synchronization fails
     * @throws AuthException    if the current user session is expired or invalid
     * @throws StorageException if reading or updating local storage fails
     */
    public SyncStatus synchronize() throws SyncException, AuthException, StorageException {
        simulateNetworkLatency();
        currentStatus = SyncStatus.SYNCED;
        LOG.info("Simulated remote synchronization completed");
        notifier.notifyObservers(WorkspaceEventType.WORKSPACE_SYNCED);
        return currentStatus;
    }

    /**
     * Publishes a snapshot of the specified deck to the public shared catalog and
     * notifies workspace observers.
     *
     * @param deckId identifier of the non-empty deck to publish
     * @throws ValidationException if the deck does not exist or contains no
     *                             flashcards ({@link ErrorCode#DECK_EMPTY})
     * @throws SyncException       if network connectivity is unavailable or remote
     *                             upload fails
     * @throws AuthException       if the current user session is expired or invalid
     * @throws StorageException    if reading local deck data fails
     */
    public void publishDeck(String deckId) throws ValidationException, SyncException, AuthException, StorageException {
        Objects.requireNonNull(deckId, "Deck id must not be null");
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
        simulateNetworkLatency();
        LOG.info("Simulated publishing deck {} to public catalog", deckId);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, deckId);
    }

    private void simulateNetworkLatency() throws SyncException {
        try {
            Thread.sleep(TEST_NETWORK_DELAY_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SyncException(ErrorCode.SYNC_FAILED, "Remote operation interrupted", e);
        }
    }
}
