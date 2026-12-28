package it.unibg.kranki.core.port;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.Map;

import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;

/**
 * Port interface defining local persistent storage operations required by the
 * core layer.
 *
 * <p>
 * Requirements: REQ-02, REQ-03, REQ-20, REQ-21, REQ-22.
 * </p>
 */
public interface LocalRepository {

    /**
     * Loads the active user's workspace from local storage, including decks,
     * pending deletion tombstones, and preferences. Returns an empty workspace with
     * default preferences if no local data exists yet.
     *
     * <p>
     * Requirements: REQ-02, REQ-03, REQ-20.
     * </p>
     *
     * @return the reconstructed {@link Workspace}
     * @throws StorageException if existing local files cannot be read or are
     *                          corrupted
     */
    Workspace loadWorkspace() throws StorageException;

    /**
     * Persists a single deck atomically to local storage and updates the local deck
     * index.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param deck the deck to save (must not be {@code null})
     * @throws StorageException if writing to local storage fails
     */
    void saveDeck(Deck deck) throws StorageException;

    /**
     * Deletes a deck file from local storage and records a deletion tombstone in
     * the local deck index for future remote synchronization.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param deckId    identifier of the deleted deck
     * @param deletedAt timestamp of the deletion
     * @throws StorageException if updating local storage fails
     */
    void deleteDeck(String deckId, Instant deletedAt) throws StorageException;

    /**
     * Removes deletion tombstones from the local deck index after they have been
     * synchronized with the remote repository.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param deckIds identifiers of the synchronized deck deletions
     * @throws StorageException if updating the local deck index fails
     */
    void removeDeckTombstones(Collection<String> deckIds) throws StorageException;

    /**
     * Persists the user's global preferences atomically to local storage.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @param preferences the preferences to save (must not be {@code null})
     * @throws StorageException if writing to local storage fails
     */
    void savePreferences(UserPreferences preferences) throws StorageException;

    /**
     * Loads all persisted monthly study-statistics partitions for the active user
     * from local storage. Returns an empty {@link StudyStats} instance if no local
     * statistics exist yet.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @return the reconstructed {@link StudyStats}
     * @throws StorageException if existing local statistics files cannot be read or
     *                          are corrupted
     */
    StudyStats loadStats() throws StorageException;

    /**
     * Persists a single monthly study-statistics partition atomically to local
     * storage.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param month     target {@link YearMonth} partition (must not be
     *                  {@code null})
     * @param partition map of daily statistics belonging to {@code month} (must not
     *                  be {@code null})
     * @throws StorageException if writing to local storage fails
     */
    void saveStatsPartition(YearMonth month, Map<LocalDate, DailyStats> partition) throws StorageException;
}
