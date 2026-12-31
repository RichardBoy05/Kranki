package it.unibg.kranki.core.fake;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.RemoteDeckEntry;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.port.RemoteSyncGateway;

/**
 * In-memory fake implementation of {@link RemoteSyncGateway} simulating a
 * remote Firebase backend for testing bidirectional synchronization, tombstone
 * handling, preferences sync, and statistics merging without network I/O.
 *
 * <p>
 * Provides seeding helpers to mimic changes made on a second device, call logs
 * to verify minimal network traffic, error injection, and an optional hook on
 * {@link #fetchRemoteIndex()} to simulate concurrent session closure
 * deterministically without threads or sleeps.
 * </p>
 */
public class FakeRemoteSyncGateway implements RemoteSyncGateway {

    private final Map<String, RemoteDeckEntry> remoteIndex = new LinkedHashMap<>();
    private final Map<String, Deck> remoteDecks = new LinkedHashMap<>();
    private UserPreferences remotePreferences;
    private final Map<YearMonth, Map<LocalDate, DailyStats>> remoteStats = new TreeMap<>();

    private final List<String> pushedDeckIds = new ArrayList<>();
    private final List<String> pulledDeckIds = new ArrayList<>();
    private final Map<String, Instant> pushedDeletions = new LinkedHashMap<>();
    private int pushedPreferencesCount;
    private final List<YearMonth> pushedStatsMonths = new ArrayList<>();

    private SyncException syncFailure;
    private AuthException authFailure;
    private Runnable onFetchRemoteIndex;

    /**
     * Creates an empty fake remote synchronization gateway with no remote decks,
     * preferences, or statistics.
     */
    public FakeRemoteSyncGateway() {
        // Initialized as an empty remote repository.
    }

    @Override
    public List<RemoteDeckEntry> fetchRemoteIndex() throws SyncException, AuthException {
        checkFailures();
        // Hook allows tests to simulate concurrent logout/mutation during network I/O.
        if (onFetchRemoteIndex != null) {
            onFetchRemoteIndex.run();
        }
        return List.copyOf(remoteIndex.values());
    }

    @Override
    public Optional<Deck> pullDeck(String deckId) throws SyncException, AuthException {
        Objects.requireNonNull(deckId, "deckId must not be null");
        checkFailures();
        String cleanId = deckId.strip();
        pulledDeckIds.add(cleanId);
        Deck stored = remoteDecks.get(cleanId);
        return stored == null ? Optional.empty() : Optional.of(stored.copySnapshot());
    }

    @Override
    public void pushDeck(Deck deck) throws SyncException, AuthException {
        Objects.requireNonNull(deck, "deck must not be null");
        checkFailures();
        Deck snapshot = deck.copySnapshot();
        remoteDecks.put(snapshot.getId(), snapshot);
        remoteIndex.put(snapshot.getId(),
                new RemoteDeckEntry(snapshot.getId(), snapshot.getName(), snapshot.getUpdatedAt(), false));
        pushedDeckIds.add(snapshot.getId());
    }

    @Override
    public void pushDeckDeletion(String deckId, Instant deletedAt) throws SyncException, AuthException {
        Objects.requireNonNull(deckId, "deckId must not be null");
        Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        checkFailures();
        String cleanId = deckId.strip();
        remoteDecks.remove(cleanId);
        remoteIndex.put(cleanId, new RemoteDeckEntry(cleanId, "", deletedAt, true));
        pushedDeletions.put(cleanId, deletedAt);
    }

    @Override
    public Optional<UserPreferences> pullPreferences() throws SyncException, AuthException {
        checkFailures();
        return Optional.ofNullable(remotePreferences);
    }

    @Override
    public void pushPreferences(UserPreferences preferences) throws SyncException, AuthException {
        Objects.requireNonNull(preferences, "preferences must not be null");
        checkFailures();
        remotePreferences = preferences;
        pushedPreferencesCount++;
    }

    @Override
    public Map<YearMonth, Map<LocalDate, DailyStats>> pullAllStats() throws SyncException, AuthException {
        checkFailures();
        return copyStatsMap(remoteStats);
    }

    @Override
    public void pushStatsPartition(YearMonth month, Map<LocalDate, DailyStats> partition)
            throws SyncException, AuthException {
        Objects.requireNonNull(month, "month must not be null");
        Objects.requireNonNull(partition, "partition must not be null");
        checkFailures();
        remoteStats.put(month, copyPartition(partition));
        pushedStatsMonths.add(month);
    }

    /**
     * Seeds an active deck and its matching remote index entry as if uploaded by
     * another device.
     *
     * @param deck deck to place on the fake remote backend (must not be
     *             {@code null})
     */
    public void seedRemoteDeck(Deck deck) {
        Objects.requireNonNull(deck, "deck must not be null");
        Deck snapshot = deck.copySnapshot();
        remoteDecks.put(snapshot.getId(), snapshot);
        remoteIndex.put(snapshot.getId(),
                new RemoteDeckEntry(snapshot.getId(), snapshot.getName(), snapshot.getUpdatedAt(), false));
    }

    /**
     * Seeds a remote deletion tombstone and removes any active remote deck for the
     * same identifier.
     *
     * @param deckId    identifier of the remotely deleted deck (must not be
     *                  {@code null})
     * @param deletedAt deletion timestamp (must not be {@code null})
     */
    public void seedRemoteTombstone(String deckId, Instant deletedAt) {
        Objects.requireNonNull(deckId, "deckId must not be null");
        Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        String cleanId = deckId.strip();
        remoteDecks.remove(cleanId);
        remoteIndex.put(cleanId, new RemoteDeckEntry(cleanId, "", deletedAt, true));
    }

    /**
     * Seeds the remote global user preferences.
     *
     * @param preferences preferences to expose on remote storage (may be
     *                    {@code null} to simulate an unset remote node)
     */
    public void seedRemotePreferences(UserPreferences preferences) {
        this.remotePreferences = preferences;
    }

    /**
     * Seeds a monthly study-statistics partition on the fake remote backend.
     *
     * @param month     target partition month (must not be {@code null})
     * @param partition daily statistics entries for {@code month} (must not be
     *                  {@code null})
     */
    public void seedRemoteStatsPartition(YearMonth month, Map<LocalDate, DailyStats> partition) {
        Objects.requireNonNull(month, "month must not be null");
        Objects.requireNonNull(partition, "partition must not be null");
        remoteStats.put(month, copyPartition(partition));
    }

    /**
     * Configures a {@link SyncException} thrown by subsequent remote operations.
     *
     * @param syncFailure exception to throw, or {@code null} to disable
     */
    public void setSyncFailure(SyncException syncFailure) {
        this.syncFailure = syncFailure;
    }

    /**
     * Configures an {@link AuthException} thrown by subsequent remote operations.
     * Takes precedence over {@link #setSyncFailure(SyncException)} when both are
     * set.
     *
     * @param authFailure exception to throw, or {@code null} to disable
     */
    public void setAuthFailure(AuthException authFailure) {
        this.authFailure = authFailure;
    }

    /**
     * Installs an optional callback invoked during {@link #fetchRemoteIndex()} to
     * simulate concurrent session or workspace changes during network I/O.
     *
     * @param onFetchRemoteIndex callback to invoke, or {@code null} to disable
     */
    public void setOnFetchRemoteIndex(Runnable onFetchRemoteIndex) {
        this.onFetchRemoteIndex = onFetchRemoteIndex;
    }

    /**
     * Returns a defensive snapshot of an active remote deck.
     *
     * @param deckId target deck identifier
     * @return {@link Optional} containing the remote deck snapshot
     */
    public Optional<Deck> getRemoteDeck(String deckId) {
        Deck deck = remoteDecks.get(deckId);
        return deck == null ? Optional.empty() : Optional.of(deck.copySnapshot());
    }

    /**
     * Returns an unmodifiable view of the current remote deck index.
     *
     * @return unmodifiable map keyed by deck ID
     */
    public Map<String, RemoteDeckEntry> getRemoteIndex() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(remoteIndex));
    }

    /**
     * Returns the current remote user preferences, if set.
     *
     * @return {@link Optional} containing remote preferences
     */
    public Optional<UserPreferences> getRemotePreferences() {
        return Optional.ofNullable(remotePreferences);
    }

    /**
     * Returns an unmodifiable deep copy of all remote study-statistics partitions.
     *
     * @return unmodifiable map of monthly statistics partitions
     */
    public Map<YearMonth, Map<LocalDate, DailyStats>> getRemoteStats() {
        return copyStatsMap(remoteStats);
    }

    /**
     * Returns the ordered list of deck IDs uploaded via {@link #pushDeck(Deck)}.
     *
     * @return unmodifiable list of pushed deck IDs
     */
    public List<String> getPushedDeckIds() {
        return List.copyOf(pushedDeckIds);
    }

    /**
     * Returns the ordered list of deck IDs requested via {@link #pullDeck(String)}.
     *
     * @return unmodifiable list of pulled deck IDs
     */
    public List<String> getPulledDeckIds() {
        return List.copyOf(pulledDeckIds);
    }

    /**
     * Returns the deck deletions uploaded via
     * {@link #pushDeckDeletion(String, Instant)}.
     *
     * @return unmodifiable map from deck ID to deletion timestamp
     */
    public Map<String, Instant> getPushedDeletions() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(pushedDeletions));
    }

    /**
     * Returns how many times {@link #pushPreferences(UserPreferences)} was called.
     *
     * @return preferences push count
     */
    public int getPushedPreferencesCount() {
        return pushedPreferencesCount;
    }

    /**
     * Returns the ordered list of months uploaded via {@link #pushStatsPartition}.
     *
     * @return unmodifiable list of pushed partition months
     */
    public List<YearMonth> getPushedStatsMonths() {
        return List.copyOf(pushedStatsMonths);
    }

    /**
     * Throws any configured authentication or synchronization failure before
     * executing a remote call.
     *
     * @throws AuthException when {@link #authFailure} is configured
     * @throws SyncException when {@link #syncFailure} is configured
     */
    private void checkFailures() throws AuthException, SyncException {
        if (authFailure != null) {
            throw authFailure;
        }
        if (syncFailure != null) {
            throw syncFailure;
        }
    }

    /**
     * Creates an unmodifiable sorted snapshot copy of a single monthly partition.
     *
     * @param partition source daily statistics map
     * @return immutable copy of {@code partition}
     */
    private static Map<LocalDate, DailyStats> copyPartition(Map<LocalDate, DailyStats> partition) {
        return partition.isEmpty() ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(partition));
    }

    /**
     * Creates an unmodifiable deep snapshot copy of all monthly statistics
     * partitions.
     *
     * @param source map of partitions to copy
     * @return immutable copy preserving chronological order
     */
    private static Map<YearMonth, Map<LocalDate, DailyStats>> copyStatsMap(
            Map<YearMonth, Map<LocalDate, DailyStats>> source) {
        if (source.isEmpty()) {
            return Map.of();
        }
        Map<YearMonth, Map<LocalDate, DailyStats>> copy = new TreeMap<>();
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> entry : source.entrySet()) {
            copy.put(entry.getKey(), copyPartition(entry.getValue()));
        }
        return Collections.unmodifiableMap(copy);
    }
}
