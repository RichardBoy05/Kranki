package it.unibg.kranki.core.fake;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.port.LocalRepository;

/**
 * In-memory fake implementation of {@link LocalRepository} for testing service
 * persistence, rollback, and notification ordering without touching the local
 * filesystem.
 *
 * <p>
 * Saved decks are cloned via {@link Deck#copySnapshot()} to prevent false
 * positives caused by tests observing live in-memory mutations that were never
 * persisted. Individual operations support explicit {@link StorageException}
 * injection.
 * </p>
 */
public class FakeLocalRepository implements LocalRepository {

    private Workspace workspaceToLoad = new Workspace();
    private StudyStats statsToLoad = StudyStats.empty();

    private final Map<String, Deck> savedDecks = new LinkedHashMap<>();
    private final List<String> savedDeckHistory = new ArrayList<>();
    private final Map<String, Instant> deletedDecks = new LinkedHashMap<>();
    private final Set<String> removedTombstones = new LinkedHashSet<>();
    private UserPreferences savedPreferences;
    private int savePreferencesCalls;
    private final Map<YearMonth, Map<LocalDate, DailyStats>> savedStatsPartitions = new LinkedHashMap<>();
    private int saveStatsCalls;

    private StorageException loadWorkspaceFailure;
    private StorageException loadStatsFailure;
    private StorageException saveDeckFailure;
    private StorageException deleteDeckFailure;
    private StorageException savePreferencesFailure;
    private StorageException saveStatsFailure;

    /**
     * Creates a fake local repository initialized with an empty workspace and empty
     * study statistics.
     */
    public FakeLocalRepository() {
        // Default empty state prepared for in-memory orchestration tests.
    }

    @Override
    public Workspace loadWorkspace() throws StorageException {
        throwIfConfigured(loadWorkspaceFailure);
        return workspaceToLoad;
    }

    @Override
    public void saveDeck(Deck deck) throws StorageException {
        Objects.requireNonNull(deck, "deck must not be null");
        throwIfConfigured(saveDeckFailure);
        // Snapshot the deck so later RAM mutations do not silently update stored data.
        savedDecks.put(deck.getId(), deck.copySnapshot());
        savedDeckHistory.add(deck.getId());
    }

    @Override
    public void deleteDeck(String deckId, Instant deletedAt) throws StorageException {
        Objects.requireNonNull(deckId, "deckId must not be null");
        Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        throwIfConfigured(deleteDeckFailure);
        String cleanId = deckId.strip();
        savedDecks.remove(cleanId);
        deletedDecks.put(cleanId, deletedAt);
    }

    @Override
    public void removeDeckTombstones(Collection<String> deckIds) throws StorageException {
        Objects.requireNonNull(deckIds, "deckIds must not be null");
        for (String deckId : deckIds) {
            if (deckId != null && !deckId.isBlank()) {
                String cleanId = deckId.strip();
                deletedDecks.remove(cleanId);
                removedTombstones.add(cleanId);
            }
        }
    }

    @Override
    public void savePreferences(UserPreferences preferences) throws StorageException {
        Objects.requireNonNull(preferences, "preferences must not be null");
        throwIfConfigured(savePreferencesFailure);
        savedPreferences = preferences;
        savePreferencesCalls++;
    }

    @Override
    public StudyStats loadStats() throws StorageException {
        throwIfConfigured(loadStatsFailure);
        return statsToLoad;
    }

    @Override
    public void saveStatsPartition(YearMonth month, Map<LocalDate, DailyStats> partition) throws StorageException {
        Objects.requireNonNull(month, "month must not be null");
        Objects.requireNonNull(partition, "partition must not be null");
        throwIfConfigured(saveStatsFailure);
        Map<LocalDate, DailyStats> copy = partition.isEmpty() ? Map.of()
                : Collections.unmodifiableMap(new TreeMap<>(partition));
        savedStatsPartitions.put(month, copy);
        saveStatsCalls++;
    }

    /**
     * Sets the workspace instance returned by {@link #loadWorkspace()}.
     *
     * @param workspaceToLoad workspace to return (must not be {@code null})
     */
    public void setWorkspaceToLoad(Workspace workspaceToLoad) {
        this.workspaceToLoad = Objects.requireNonNull(workspaceToLoad, "workspaceToLoad must not be null");
    }

    /**
     * Sets the study statistics aggregate returned by {@link #loadStats()}.
     *
     * @param statsToLoad study statistics to return (must not be {@code null})
     */
    public void setStatsToLoad(StudyStats statsToLoad) {
        this.statsToLoad = Objects.requireNonNull(statsToLoad, "statsToLoad must not be null");
    }

    /**
     * Configures a failure thrown by {@link #loadWorkspace()}.
     *
     * @param failure exception to throw, or {@code null} to disable
     */
    public void setLoadWorkspaceFailure(StorageException failure) {
        this.loadWorkspaceFailure = failure;
    }

    /**
     * Configures a failure thrown by {@link #loadStats()}.
     *
     * @param failure exception to throw, or {@code null} to disable
     */
    public void setLoadStatsFailure(StorageException failure) {
        this.loadStatsFailure = failure;
    }

    /**
     * Configures a failure thrown by {@link #saveDeck(Deck)}.
     *
     * @param failure exception to throw, or {@code null} to disable
     */
    public void setSaveDeckFailure(StorageException failure) {
        this.saveDeckFailure = failure;
    }

    /**
     * Configures a failure thrown by {@link #deleteDeck(String, Instant)}.
     *
     * @param failure exception to throw, or {@code null} to disable
     */
    public void setDeleteDeckFailure(StorageException failure) {
        this.deleteDeckFailure = failure;
    }

    /**
     * Configures a failure thrown by {@link #savePreferences(UserPreferences)}.
     *
     * @param failure exception to throw, or {@code null} to disable
     */
    public void setSavePreferencesFailure(StorageException failure) {
        this.savePreferencesFailure = failure;
    }

    /**
     * Configures a failure thrown by {@link #saveStatsPartition}.
     *
     * @param failure exception to throw, or {@code null} to disable
     */
    public void setSaveStatsFailure(StorageException failure) {
        this.saveStatsFailure = failure;
    }

    /**
     * Retrieves a defensive snapshot of a previously saved deck.
     *
     * @param deckId target deck identifier
     * @return {@link Optional} containing the saved deck copy, or empty if absent
     */
    public Optional<Deck> getSavedDeck(String deckId) {
        Deck deck = savedDecks.get(deckId);
        return deck == null ? Optional.empty() : Optional.of(deck.copySnapshot());
    }

    /**
     * Returns an unmodifiable map of defensive snapshots for all currently saved
     * decks.
     *
     * @return unmodifiable map keyed by deck ID
     */
    public Map<String, Deck> getSavedDecks() {
        Map<String, Deck> copy = new LinkedHashMap<>(savedDecks.size());
        for (Map.Entry<String, Deck> entry : savedDecks.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().copySnapshot());
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Returns the ordered list of deck IDs passed to {@link #saveDeck(Deck)},
     * including repeated saves of the same deck.
     *
     * @return unmodifiable save invocation history
     */
    public List<String> getSavedDeckHistory() {
        return List.copyOf(savedDeckHistory);
    }

    /**
     * Returns the total number of successful {@link #saveDeck(Deck)} calls.
     *
     * @return deck save invocation count
     */
    public int getSaveDeckCalls() {
        return savedDeckHistory.size();
    }

    /**
     * Returns an unmodifiable snapshot of pending deleted-deck tombstones currently
     * recorded in this repository.
     *
     * @return unmodifiable map from deck ID to deletion timestamp
     */
    public Map<String, Instant> getDeletedDecks() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(deletedDecks));
    }

    /**
     * Returns all deck IDs acknowledged via {@link #removeDeckTombstones}.
     *
     * @return unmodifiable set of removed tombstone IDs
     */
    public Set<String> getRemovedTombstones() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(removedTombstones));
    }

    /**
     * Returns the most recently persisted {@link UserPreferences}, if any.
     *
     * @return {@link Optional} containing saved preferences
     */
    public Optional<UserPreferences> getSavedPreferences() {
        return Optional.ofNullable(savedPreferences);
    }

    /**
     * Returns the total number of successful {@link #savePreferences} calls.
     *
     * @return preferences save invocation count
     */
    public int getSavePreferencesCalls() {
        return savePreferencesCalls;
    }

    /**
     * Returns the most recently persisted statistics partition for {@code month},
     * or an empty map if none was saved.
     *
     * @param month partition month to inspect
     * @return unmodifiable map of daily statistics for {@code month}
     */
    public Map<LocalDate, DailyStats> getSavedStatsPartition(YearMonth month) {
        return savedStatsPartitions.getOrDefault(month, Map.of());
    }

    /**
     * Returns the total number of successful {@link #saveStatsPartition} calls.
     *
     * @return statistics save invocation count
     */
    public int getSaveStatsCalls() {
        return saveStatsCalls;
    }

    /**
     * Throws the supplied storage exception when configured.
     *
     * @param failure exception to throw, or {@code null} for no error
     * @throws StorageException configured simulated failure
     */
    private static void throwIfConfigured(StorageException failure) throws StorageException {
        if (failure != null) {
            throw failure;
        }
    }
}
