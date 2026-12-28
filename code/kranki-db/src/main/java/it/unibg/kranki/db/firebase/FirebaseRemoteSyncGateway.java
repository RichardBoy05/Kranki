package it.unibg.kranki.db.firebase;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.RemoteDeckEntry;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.port.RemoteSyncGateway;
import it.unibg.kranki.db.config.LocalConfig;
import it.unibg.kranki.db.serialization.JsonCodec;

/**
 * {@link RemoteSyncGateway} implementation backed by Firebase Realtime Database
 * REST APIs. Performs pure remote I/O without mutating the in-memory workspace.
 *
 * <p>
 * Requirements: REQ-02, REQ-03, REQ-20, REQ-21, REQ-22.
 * </p>
 */
public class FirebaseRemoteSyncGateway implements RemoteSyncGateway {

    private static final Logger LOGGER = LogManager.getLogger(FirebaseRemoteSyncGateway.class);

    private static final String DECKS_PATH_PREFIX = "decks/";
    private static final String DECKS_INDEX_NODE = "decksIndex";
    private static final String PREFERENCES_NODE = "meta/preferences";
    private static final String STATS_NODE = "stats";
    private static final String STATS_PATH_PREFIX = "stats/";

    private final FirebaseRestClient restClient;
    private final LocalConfig localConfig;

    /**
     * Creates a remote sync gateway using the given REST client and local user
     * configuration.
     *
     * @param restClient  the Firebase REST client executing authenticated RTDB
     *                    calls
     * @param localConfig the local configuration providing the active user ID
     */
    public FirebaseRemoteSyncGateway(FirebaseRestClient restClient, LocalConfig localConfig) {
        this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
        this.localConfig = Objects.requireNonNull(localConfig, "localConfig must not be null");
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     */
    @Override
    public List<RemoteDeckEntry> fetchRemoteIndex() throws SyncException, AuthException {
        String json = restClient.getRtdb(userNode(DECKS_INDEX_NODE));
        try {
            List<RemoteDeckEntry> entries = JsonCodec.deckIndexFromJson(json);
            LOGGER.debug("Fetched {} entry/entries from remote deck index", entries.size());
            return entries;
        } catch (IllegalArgumentException e) {
            throw new SyncException(ErrorCode.SYNC_FAILED, "Invalid remote deck index JSON", e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     */
    @Override
    public Optional<Deck> pullDeck(String deckId) throws SyncException, AuthException {
        String cleanId = validateDeckId(deckId);
        String json = restClient.getRtdb(userNode(DECKS_PATH_PREFIX + cleanId));
        if (isNullOrEmptyResponse(json)) {
            return Optional.empty();
        }
        try {
            return Optional.of(JsonCodec.deckFromJson(json));
        } catch (IllegalArgumentException e) {
            throw new SyncException(ErrorCode.SYNC_FAILED, "Invalid remote deck JSON for id: " + cleanId, e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     */
    @Override
    public void pushDeck(Deck deck) throws SyncException, AuthException {
        Objects.requireNonNull(deck, "deck must not be null");
        restClient.putRtdb(userNode(DECKS_PATH_PREFIX + deck.getId()), JsonCodec.toJson(deck));

        RemoteDeckEntry indexEntry = new RemoteDeckEntry(deck.getId(), deck.getName(), deck.getUpdatedAt(), false);
        restClient.putRtdb(userNode(DECKS_INDEX_NODE + "/" + deck.getId()), JsonCodec.toJson(indexEntry));
        LOGGER.debug("Pushed deck {} to Firebase RTDB", deck.getId());
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-03.
     * </p>
     */
    @Override
    public void pushDeckDeletion(String deckId, Instant deletedAt) throws SyncException, AuthException {
        String cleanId = validateDeckId(deckId);
        Objects.requireNonNull(deletedAt, "deletedAt must not be null");

        restClient.deleteRtdb(userNode(DECKS_PATH_PREFIX + cleanId));

        RemoteDeckEntry tombstone = new RemoteDeckEntry(cleanId, "", deletedAt, true);
        restClient.putRtdb(userNode(DECKS_INDEX_NODE + "/" + cleanId), JsonCodec.toJson(tombstone));
        LOGGER.debug("Pushed deletion tombstone for deck {} to Firebase RTDB", cleanId);
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Override
    public Optional<UserPreferences> pullPreferences() throws SyncException, AuthException {
        String json = restClient.getRtdb(userNode(PREFERENCES_NODE));
        if (isNullOrEmptyResponse(json)) {
            return Optional.empty();
        }
        try {
            return Optional.of(JsonCodec.preferencesFromJson(json));
        } catch (IllegalArgumentException e) {
            throw new SyncException(ErrorCode.SYNC_FAILED, "Invalid remote preferences JSON", e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Override
    public void pushPreferences(UserPreferences preferences) throws SyncException, AuthException {
        Objects.requireNonNull(preferences, "preferences must not be null");
        restClient.putRtdb(userNode(PREFERENCES_NODE), JsonCodec.toJson(preferences));
        LOGGER.debug("Pushed user preferences to Firebase RTDB");
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Override
    public Map<YearMonth, Map<LocalDate, DailyStats>> pullAllStats() throws SyncException, AuthException {
        String json = restClient.getRtdb(userNode(STATS_NODE));
        try {
            Map<YearMonth, Map<LocalDate, DailyStats>> stats = JsonCodec.allStatsFromJson(json);
            LOGGER.debug("Fetched remote stats across {} month(s)", stats.size());
            return stats;
        } catch (IllegalArgumentException e) {
            throw new SyncException(ErrorCode.SYNC_FAILED, "Invalid remote stats JSON", e);
        }
    }

    /**
     * {@inheritDoc}
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Override
    public void pushStatsPartition(YearMonth month, Map<LocalDate, DailyStats> partition)
            throws SyncException, AuthException {
        Objects.requireNonNull(month, "month must not be null");
        Objects.requireNonNull(partition, "partition must not be null");
        String nodePath = userNode(STATS_PATH_PREFIX + month);
        if (partition.isEmpty()) {
            restClient.deleteRtdb(nodePath);
            LOGGER.debug("Removed empty stats partition {} from Firebase RTDB", month);
            return;
        }
        restClient.putRtdb(nodePath, JsonCodec.statsPartitionToJson(month, partition));
        LOGGER.debug("Pushed stats partition {} to Firebase RTDB", month);
    }

    private String userNode(String relativePath) {
        return "users/" + localConfig.getActiveUid() + "/" + relativePath;
    }

    private static String validateDeckId(String deckId) {
        if (deckId == null || deckId.isBlank()) {
            throw new IllegalArgumentException("deckId must not be null or blank");
        }
        String trimmed = deckId.trim();
        if (trimmed.contains("/") || trimmed.contains("\\") || trimmed.contains("..")) {
            throw new IllegalArgumentException("deckId contains invalid path characters");
        }
        return trimmed;
    }

    private static boolean isNullOrEmptyResponse(String json) {
        return json == null || json.isBlank() || "null".equals(json.trim());
    }
}
