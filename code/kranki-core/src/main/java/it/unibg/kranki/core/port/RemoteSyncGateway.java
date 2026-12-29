package it.unibg.kranki.core.port;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.RemoteDeckEntry;
import it.unibg.kranki.core.model.UserPreferences;

/**
 * Port interface defining remote cloud synchronization operations required by
 * the core layer.
 *
 * <p>
 * Requirements: REQ-02, REQ-03, REQ-20, REQ-21, REQ-22.
 * </p>
 */
public interface RemoteSyncGateway {

    /**
     * Fetches the lightweight remote deck index for the authenticated user,
     * including active decks and deleted-deck tombstones.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @return list of {@link RemoteDeckEntry} metadata (empty if no remote index
     *         exists yet)
     * @throws SyncException if network communication or remote parsing fails
     * @throws AuthException if the user session is missing, expired, or revoked
     */
    List<RemoteDeckEntry> fetchRemoteIndex() throws SyncException, AuthException;

    /**
     * Downloads a single deck and its flashcards from the remote repository.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param deckId identifier of the deck to download
     * @return an {@link Optional} containing the remote {@link Deck}, or empty if
     *         absent
     * @throws SyncException if network communication or remote parsing fails
     * @throws AuthException if the user session is missing, expired, or revoked
     */
    Optional<Deck> pullDeck(String deckId) throws SyncException, AuthException;

    /**
     * Uploads a single deck to the remote repository and updates its entry in the
     * remote deck index.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param deck the deck to upload (must not be {@code null})
     * @throws SyncException if network communication or serialization fails
     * @throws AuthException if the user session is missing, expired, or revoked
     */
    void pushDeck(Deck deck) throws SyncException, AuthException;

    /**
     * Removes a deck from the remote repository and records a deletion tombstone in
     * the remote deck index.
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     *
     * @param deckId    identifier of the deleted deck
     * @param deletedAt timestamp of the deletion
     * @throws SyncException if network communication fails
     * @throws AuthException if the user session is missing, expired, or revoked
     */
    void pushDeckDeletion(String deckId, Instant deletedAt) throws SyncException, AuthException;

    /**
     * Downloads the user's global preferences from the remote repository.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @return an {@link Optional} containing the remote {@link UserPreferences}, or
     *         empty if not set
     * @throws SyncException if network communication or remote parsing fails
     * @throws AuthException if the user session is missing, expired, or revoked
     */
    Optional<UserPreferences> pullPreferences() throws SyncException, AuthException;

    /**
     * Uploads the user's global preferences to the remote repository.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @param preferences the preferences to upload (must not be {@code null})
     * @throws SyncException if network communication or serialization fails
     * @throws AuthException if the user session is missing, expired, or revoked
     */
    void pushPreferences(UserPreferences preferences) throws SyncException, AuthException;

    /**
     * Downloads all persisted monthly study-statistics partitions for the
     * authenticated user from the remote repository.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @return map of {@link YearMonth} partitions containing per-day
     *         {@link DailyStats} (empty if no remote statistics exist yet)
     * @throws SyncException if network communication or remote parsing fails
     * @throws AuthException if the user session is missing, expired, or revoked
     */
    Map<YearMonth, Map<LocalDate, DailyStats>> pullAllStats() throws SyncException, AuthException;

    /**
     * Uploads or replaces a single monthly study-statistics partition on the remote
     * repository.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param month     target {@link YearMonth} partition (must not be
     *                  {@code null})
     * @param partition map of daily statistics belonging to {@code month} (must not
     *                  be {@code null})
     * @throws SyncException if network communication or serialization fails
     * @throws AuthException if the user session is missing, expired, or revoked
     */
    void pushStatsPartition(YearMonth month, Map<LocalDate, DailyStats> partition) throws SyncException, AuthException;
}
