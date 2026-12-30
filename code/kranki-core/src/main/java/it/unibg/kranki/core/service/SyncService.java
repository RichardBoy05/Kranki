package it.unibg.kranki.core.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.RemoteDeckEntry;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.port.LocalRepository;
import it.unibg.kranki.core.port.RemoteSyncGateway;
import it.unibg.kranki.core.types.SyncStatus;

/**
 * Application service facade coordinating bidirectional remote synchronization
 * between the active {@link Workspace}, {@link LocalRepository}, and
 * {@link RemoteSyncGateway}.
 *
 * <p>
 * Network calls execute outside the {@link AppSession} monitor to avoid
 * blocking UI queries, using a temporary Last-Write-Wins strategy on concurrent
 * deck timestamp divergences until manual conflict resolution is introduced.
 * </p>
 *
 * <p>
 * Requirements: REQ-02.
 * </p>
 */
public class SyncService {

    private static final Logger LOG = LogManager.getLogger(SyncService.class);

    private final AppSession appSession;
    private final WorkspaceNotifier notifier;
    private final LocalRepository localRepository;
    private final RemoteSyncGateway remoteSyncGateway;
    private final Object syncExecutionLock = new Object();

    /**
     * Creates a synchronization service backed by the active session, local
     * storage, remote gateway, and workspace event notifier.
     *
     * @param appSession        shared session holding the active workspace
     * @param notifier          shared workspace event broadcaster
     * @param localRepository   port for persisting synchronized decks and
     *                          preferences
     * @param remoteSyncGateway port for remote cloud synchronization
     */
    public SyncService(AppSession appSession, WorkspaceNotifier notifier, LocalRepository localRepository,
            RemoteSyncGateway remoteSyncGateway) {
        this.appSession = Objects.requireNonNull(appSession, "App session must not be null");
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
        this.localRepository = Objects.requireNonNull(localRepository, "Local repository must not be null");
        this.remoteSyncGateway = Objects.requireNonNull(remoteSyncGateway, "Remote sync gateway must not be null");
    }

    /**
     * Computes the current synchronization state of the active workspace, study
     * statistics, and global user preferences relative to their last synchronized
     * state.
     *
     * @return {@link SyncStatus#PENDING_CHANGES} if any deck, deletion tombstone,
     *         statistics partition, or preference has unsynchronized changes,
     *         otherwise {@link SyncStatus#SYNCED}
     */
    public SyncStatus getSyncStatus() {
        synchronized (appSession) {
            if (!appSession.isAuthenticated()) {
                return SyncStatus.SYNCED;
            }
            Workspace workspace = appSession.requireWorkspace();
            StudyStats studyStats = appSession.requireStudyStats();
            if (!workspace.getDeletedDeckTombstones().isEmpty() || studyStats.hasUnsyncedPartitions()
                    || appSession.hasUnsyncedPreferences()) {
                return SyncStatus.PENDING_CHANGES;
            }
            boolean hasDirtyDeck = workspace.getDecks().stream().anyMatch(Deck::hasUnsyncedChanges);
            return hasDirtyDeck ? SyncStatus.PENDING_CHANGES : SyncStatus.SYNCED;
        }
    }

    /**
     * Synchronizes local workspace decks, deletion tombstones, preferences, and
     * study statistics with the remote repository, persists all local updates, and
     * notifies workspace observers outside synchronization locks.
     *
     * @return resulting {@link SyncStatus} after synchronization completes
     * @throws SyncException    if network connectivity is unavailable, remote
     *                          communication fails, or a naming collision prevents
     *                          integrating a remote deck
     * @throws AuthException    if the current user session is missing or expired
     * @throws StorageException if reading or updating local storage fails
     */
    public SyncStatus synchronize() throws SyncException, AuthException, StorageException {
        CommitOutcome outcome = new CommitOutcome();
        boolean completed = false;
        try {
            synchronized (syncExecutionLock) {
                SyncSnapshot snapshot = captureSnapshot();
                List<RemoteDeckEntry> remoteIndex = remoteSyncGateway.fetchRemoteIndex();
                SyncPlan plan = buildSyncPlan(snapshot, remoteIndex);
                RemoteExecutionResult remoteResult = executeRemotePlan(snapshot, plan);
                commitSyncResults(snapshot, remoteResult, outcome);
            }
            completed = true;
        } finally {
            if (outcome.preferencesChanged) {
                notifier.notifyObservers(WorkspaceEventType.PREFERENCES_CHANGED);
            }
            if (completed || outcome.localMutations) {
                notifier.notifyObservers(WorkspaceEventType.WORKSPACE_SYNCED);
            }
        }

        LOG.info(
                "Remote synchronization completed (pushed={}, pulled={}, deleted={}, prefsUpdated={}, statsUpdated={})",
                outcome.pushedCount, outcome.pulledCount, outcome.deletedCount, outcome.preferencesChanged,
                outcome.statsUpdatedCount);

        return getSyncStatus();
    }

    /**
     * Captures a lightweight consistent snapshot of the active workspace state
     * under the session lock.
     *
     * @return immutable {@link SyncSnapshot}
     * @throws AuthException if no authenticated session is currently active
     */
    private SyncSnapshot captureSnapshot() throws AuthException {
        synchronized (appSession) {
            if (!appSession.isAuthenticated()) {
                throw new AuthException(ErrorCode.AUTH_SESSION_EXPIRED, "No active authenticated session");
            }
            Workspace workspace = appSession.requireWorkspace();
            StudyStats studyStats = appSession.requireStudyStats();
            Map<String, LocalDeckState> deckStates = new LinkedHashMap<>();
            for (Deck deck : workspace.getDecks()) {
                deckStates.put(deck.getId(), new LocalDeckState(deck.getUpdatedAt(),
                        deck.getLastSyncedAt().orElse(null), deck.hasUnsyncedChanges()));
            }
            Map<YearMonth, Map<LocalDate, DailyStats>> statsPartitions = new TreeMap<>();
            for (YearMonth month : studyStats.getAvailableMonths()) {
                statsPartitions.put(month, studyStats.getPartition(month));
            }
            return new SyncSnapshot(workspace, studyStats, Map.copyOf(deckStates), workspace.getDeletedDeckTombstones(),
                    workspace.getPreferences(), appSession.hasUnsyncedPreferences(),
                    Collections.unmodifiableMap(statsPartitions));
        }
    }

    /**
     * Reconciles the local workspace snapshot against the remote deck index into a
     * concrete plan of push, pull, and deletion actions.
     *
     * @param snapshot      local snapshot captured at sync start
     * @param remoteEntries entries returned by {@link RemoteSyncGateway}
     * @return computed {@link SyncPlan}
     */
    private static SyncPlan buildSyncPlan(SyncSnapshot snapshot, List<RemoteDeckEntry> remoteEntries) {
        Map<String, RemoteDeckEntry> remoteById = new LinkedHashMap<>(remoteEntries.size());
        Set<String> allDeckIds = new LinkedHashSet<>(snapshot.decks().keySet());
        allDeckIds.addAll(snapshot.tombstones().keySet());
        for (RemoteDeckEntry entry : remoteEntries) {
            remoteById.put(entry.deckId(), entry);
            allDeckIds.add(entry.deckId());
        }

        SyncPlan plan = new SyncPlan();
        for (String deckId : allDeckIds) {
            classifyDeckAction(deckId, snapshot.decks().get(deckId), snapshot.tombstones().get(deckId),
                    remoteById.get(deckId), plan);
        }
        return plan;
    }

    /**
     * Classifies the synchronization action required for a single deck identifier.
     *
     * @param deckId         target deck identifier
     * @param localDeck      local active deck metadata, or {@code null}
     * @param localDeletedAt local deletion timestamp, or {@code null}
     * @param remoteEntry    remote index entry, or {@code null}
     * @param plan           target plan accumulator
     */
    private static void classifyDeckAction(String deckId, LocalDeckState localDeck, Instant localDeletedAt,
            RemoteDeckEntry remoteEntry, SyncPlan plan) {
        if (remoteEntry == null) {
            classifyLocalOnly(deckId, localDeck, localDeletedAt, plan);
            return;
        }
        if (localDeck != null) {
            classifyActiveLocalAndRemote(deckId, localDeck, remoteEntry, plan);
            return;
        }
        if (localDeletedAt != null) {
            classifyTombstoneAndRemote(deckId, localDeletedAt, remoteEntry, plan);
            return;
        }
        if (!remoteEntry.deleted()) {
            plan.decksToPull().add(deckId);
        }
    }

    private static void classifyLocalOnly(String deckId, LocalDeckState localDeck, Instant localDeletedAt,
            SyncPlan plan) {
        if (localDeck != null) {
            plan.decksToPush().add(deckId);
        } else if (localDeletedAt != null) {
            plan.deletionsToPush().put(deckId, localDeletedAt);
            plan.tombstonesToAck().add(deckId);
        }
    }

    private static void classifyActiveLocalAndRemote(String deckId, LocalDeckState localDeck,
            RemoteDeckEntry remoteEntry, SyncPlan plan) {
        if (remoteEntry.deleted()) {
            classifyActiveVsRemoteTombstone(deckId, localDeck, remoteEntry.updatedAt(), plan);
            return;
        }
        boolean remoteChanged = localDeck.lastSyncedAt() == null
                || !remoteEntry.updatedAt().equals(localDeck.lastSyncedAt());
        if (localDeck.unsynced() && !remoteChanged) {
            plan.decksToPush().add(deckId);
        } else if (!localDeck.unsynced() && remoteChanged) {
            plan.decksToPull().add(deckId);
        } else if (localDeck.unsynced() && remoteChanged) {
            resolveActiveDivergence(deckId, localDeck.updatedAt(), remoteEntry.updatedAt(), plan);
        }
    }

    private static void classifyActiveVsRemoteTombstone(String deckId, LocalDeckState localDeck,
            Instant remoteDeletedAt, SyncPlan plan) {
        if (!localDeck.unsynced() || remoteDeletedAt.isAfter(localDeck.updatedAt())) {
            plan.remoteDeletionsToApply().put(deckId, remoteDeletedAt);
        } else {
            plan.decksToPush().add(deckId);
        }
    }

    private static void resolveActiveDivergence(String deckId, Instant localUpdatedAt, Instant remoteUpdatedAt,
            SyncPlan plan) {
        if (remoteUpdatedAt.isAfter(localUpdatedAt)) {
            plan.decksToPull().add(deckId);
        } else {
            plan.decksToPush().add(deckId);
        }
    }

    private static void classifyTombstoneAndRemote(String deckId, Instant localDeletedAt, RemoteDeckEntry remoteEntry,
            SyncPlan plan) {
        if (remoteEntry.deleted()) {
            plan.tombstonesToAck().add(deckId);
            return;
        }
        if (remoteEntry.updatedAt().isAfter(localDeletedAt)) {
            plan.decksToPull().add(deckId);
        } else {
            plan.deletionsToPush().put(deckId, localDeletedAt);
            plan.tombstonesToAck().add(deckId);
        }
    }

    /**
     * Executes all remote HTTP operations against {@link RemoteSyncGateway} outside
     * the {@link AppSession} lock.
     *
     * @param snapshot local snapshot captured before network calls
     * @param plan     computed synchronization actions
     * @return remote payloads and confirmations to apply locally
     * @throws SyncException if remote communication or remote payload validation
     *                       fails
     * @throws AuthException if the session expires or closes during sync
     */
    private RemoteExecutionResult executeRemotePlan(SyncSnapshot snapshot, SyncPlan plan)
            throws SyncException, AuthException {
        Map<String, Instant> pushedDecks = pushPlannedDecks(snapshot, plan.decksToPush());
        pushPlannedDeletions(snapshot, plan.deletionsToPush());
        List<Deck> pulledDecks = pullPlannedDecks(snapshot, plan.decksToPull());

        ensureActiveSession(snapshot);
        UserPreferences preferencesToApply = syncPreferencesRemotely(snapshot.preferences(),
                snapshot.preferencesDirty());
        ensureActiveSession(snapshot);
        StatsSyncResult statsResult = syncStatsRemotely(snapshot);
        return new RemoteExecutionResult(pushedDecks, plan.tombstonesToAck(), pulledDecks,
                plan.remoteDeletionsToApply(), preferencesToApply, statsResult);
    }

    private Map<String, Instant> pushPlannedDecks(SyncSnapshot snapshot, List<String> deckIds)
            throws SyncException, AuthException {
        Map<String, Instant> pushed = new LinkedHashMap<>();
        for (String deckId : deckIds) {
            Optional<Deck> deckCopyOpt = copyDeckForPush(snapshot, deckId);
            if (deckCopyOpt.isEmpty()) {
                continue;
            }
            Deck deckCopy = deckCopyOpt.get();
            remoteSyncGateway.pushDeck(deckCopy);
            pushed.put(deckId, deckCopy.getUpdatedAt());
        }
        return pushed;
    }

    private void pushPlannedDeletions(SyncSnapshot snapshot, Map<String, Instant> deletions)
            throws SyncException, AuthException {
        for (Map.Entry<String, Instant> entry : deletions.entrySet()) {
            ensureActiveSession(snapshot);
            remoteSyncGateway.pushDeckDeletion(entry.getKey(), entry.getValue());
        }
    }

    private List<Deck> pullPlannedDecks(SyncSnapshot snapshot, List<String> deckIds)
            throws SyncException, AuthException {
        List<Deck> pulled = new ArrayList<>();
        for (String deckId : deckIds) {
            ensureActiveSession(snapshot);
            remoteSyncGateway.pullDeck(deckId).ifPresent(pulled::add);
        }
        return pulled;
    }

    /**
     * Synchronizes global preferences with Firebase, pushing local preferences when
     * remote storage is empty, when modified in the current session, or when they
     * differ from defaults; returns remote preferences only when local still holds
     * unmodified defaults.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @param localPrefs       local preferences from the initial snapshot
     * @param preferencesDirty {@code true} if preferences were edited locally in
     *                         the current session
     * @return remote {@link UserPreferences} to apply locally, or {@code null}
     * @throws SyncException if remote communication fails
     * @throws AuthException if authentication fails
     */
    private UserPreferences syncPreferencesRemotely(UserPreferences localPrefs, boolean preferencesDirty)
            throws SyncException, AuthException {
        Optional<UserPreferences> remotePrefsOpt = remoteSyncGateway.pullPreferences();
        if (remotePrefsOpt.isEmpty()) {
            remoteSyncGateway.pushPreferences(localPrefs);
            return null;
        }
        UserPreferences remotePrefs = remotePrefsOpt.get();
        if (remotePrefs.equals(localPrefs)) {
            return null;
        }
        if (preferencesDirty || !localPrefs.equals(new UserPreferences())) {
            remoteSyncGateway.pushPreferences(localPrefs);
            return null;
        }
        return remotePrefs;
    }

    /**
     * Validates pulled deck names upfront and applies remote outcomes to the active
     * workspace under the session lock, applying remote deletions before pulled
     * decks and persisting local files before mutating the workspace whenever
     * feasible.
     *
     * @param snapshot initial local snapshot for concurrent-change checks
     * @param result   remote results collected outside the lock
     * @param outcome  accumulator recording committed counts and mutations
     * @throws AuthException    if the session closed or changed during sync
     * @throws StorageException if persisting local files fails
     * @throws SyncException    if integrating a remote deck violates naming rules
     */
    private void commitSyncResults(SyncSnapshot snapshot, RemoteExecutionResult result, CommitOutcome outcome)
            throws AuthException, StorageException, SyncException {
        synchronized (appSession) {
            ensureActiveSession(snapshot);
            Workspace workspace = snapshot.workspace();

            validatePulledDeckNames(workspace, snapshot, result);

            markAndSavePushedDecks(workspace, result.pushedDecks(), outcome);
            acknowledgeConfirmedTombstones(workspace, snapshot.tombstones(), result.tombstonesToAck(), outcome);
            applyRemoteDeletions(workspace, snapshot, result.remoteDeletions(), outcome);
            applyPulledDecks(workspace, snapshot, result.pulledDecks(), outcome);
            applyPulledPreferences(workspace, snapshot.preferences(), result.updatedPreferences(), outcome);
            applySyncedStats(snapshot.studyStats(), result.statsResult(), outcome);
        }
    }

    /**
     * Verifies upfront that all pulled decks (not skipped due to concurrent local
     * edits) can be integrated without case-insensitive name collisions once
     * pending remote deletions are accounted for.
     *
     * @param workspace current live workspace
     * @param snapshot  initial sync snapshot
     * @param result    remote execution payload
     * @throws SyncException if any pulled deck collides with another deck name
     */
    private static void validatePulledDeckNames(Workspace workspace, SyncSnapshot snapshot,
            RemoteExecutionResult result) throws SyncException {
        if (result.pulledDecks().isEmpty()) {
            return;
        }
        Map<String, String> effectiveNames = new LinkedHashMap<>();
        for (Deck deck : workspace.getDecks()) {
            effectiveNames.put(deck.getId(), deck.getName().strip());
        }
        for (String deletedDeckId : result.remoteDeletions().keySet()) {
            if (!isModifiedSinceSnapshot(workspace, snapshot, deletedDeckId)) {
                effectiveNames.remove(deletedDeckId);
            }
        }
        for (Deck pulledDeck : result.pulledDecks()) {
            if (isModifiedSinceSnapshot(workspace, snapshot, pulledDeck.getId())) {
                continue;
            }
            String candidateName = pulledDeck.getName().strip();
            if (hasNameConflict(effectiveNames, pulledDeck.getId(), candidateName)) {
                throw new SyncException(ErrorCode.SYNC_FAILED,
                        "Unable to integrate remote deck '" + pulledDeck.getName() + "'");
            }
            effectiveNames.put(pulledDeck.getId(), candidateName);
        }
    }

    private static boolean hasNameConflict(Map<String, String> effectiveNames, String targetDeckId,
            String candidateName) {
        for (Map.Entry<String, String> entry : effectiveNames.entrySet()) {
            if (!Objects.equals(entry.getKey(), targetDeckId) && entry.getValue().equalsIgnoreCase(candidateName)) {
                return true;
            }
        }
        return false;
    }

    private void markAndSavePushedDecks(Workspace workspace, Map<String, Instant> pushedDecks, CommitOutcome outcome)
            throws StorageException {
        for (Map.Entry<String, Instant> entry : pushedDecks.entrySet()) {
            Optional<Deck> liveOpt = workspace.findDeck(entry.getKey());
            if (liveOpt.isEmpty()) {
                continue;
            }
            Deck liveDeck = liveOpt.get();
            if (liveDeck.getUpdatedAt().equals(entry.getValue())) {
                liveDeck.markSynced(entry.getValue());
                localRepository.saveDeck(liveDeck);
                outcome.recordPushed();
            }
        }
    }

    private void acknowledgeConfirmedTombstones(Workspace workspace, Map<String, Instant> snapshotTombstones,
            List<String> candidateIds, CommitOutcome outcome) throws StorageException {
        if (candidateIds.isEmpty()) {
            return;
        }
        Map<String, Instant> currentTombstones = workspace.getDeletedDeckTombstones();
        List<String> confirmedIds = new ArrayList<>();
        for (String deckId : candidateIds) {
            Instant snapshotTime = snapshotTombstones.get(deckId);
            Instant currentTime = currentTombstones.get(deckId);
            if (snapshotTime != null && snapshotTime.equals(currentTime)) {
                confirmedIds.add(deckId);
            }
        }
        if (!confirmedIds.isEmpty()) {
            localRepository.removeDeckTombstones(confirmedIds);
            workspace.acknowledgeDeletedDecks(confirmedIds);
            outcome.recordLocalMutation();
        }
    }

    private void applyRemoteDeletions(Workspace workspace, SyncSnapshot snapshot, Map<String, Instant> deletions,
            CommitOutcome outcome) throws StorageException {
        for (Map.Entry<String, Instant> entry : deletions.entrySet()) {
            String deckId = entry.getKey();
            if (isModifiedSinceSnapshot(workspace, snapshot, deckId)) {
                continue;
            }
            localRepository.deleteDeck(deckId, entry.getValue());
            localRepository.removeDeckTombstones(List.of(deckId));
            outcome.recordLocalMutation();
            if (workspace.applyRemoteDeletion(deckId)) {
                outcome.recordDeleted();
            }
        }
    }

    private void applyPulledDecks(Workspace workspace, SyncSnapshot snapshot, List<Deck> pulledDecks,
            CommitOutcome outcome) throws StorageException, SyncException {
        for (Deck pulledDeck : pulledDecks) {
            if (isModifiedSinceSnapshot(workspace, snapshot, pulledDeck.getId())) {
                continue;
            }
            pulledDeck.markSynced(pulledDeck.getUpdatedAt());
            localRepository.saveDeck(pulledDeck);
            try {
                workspace.applySyncedDeck(pulledDeck);
            } catch (ValidationException e) {
                throw new SyncException(ErrorCode.SYNC_FAILED,
                        "Unable to integrate remote deck '" + pulledDeck.getName() + "'", e);
            }
            outcome.recordPulled();
        }
    }

    /**
     * Persists and applies remote preferences when unchanged locally during network
     * I/O, and clears the in-session preferences dirty flag once alignment with the
     * snapshot is confirmed.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @param workspace     current active workspace
     * @param snapshotPrefs preferences captured before network calls
     * @param remotePrefs   remote preferences to apply, or {@code null} when
     *                      already aligned or pushed
     * @param outcome       commit outcome accumulator
     * @throws StorageException if persisting pulled preferences locally fails
     */
    private void applyPulledPreferences(Workspace workspace, UserPreferences snapshotPrefs, UserPreferences remotePrefs,
            CommitOutcome outcome) throws StorageException {
        if (!workspace.getPreferences().equals(snapshotPrefs)) {
            return;
        }
        if (remotePrefs != null) {
            localRepository.savePreferences(remotePrefs);
            workspace.updatePreferences(remotePrefs);
            outcome.recordPreferencesChanged();
        }
        appSession.clearPreferencesDirty();
    }

    /**
     * Downloads all remote statistics partitions in a single request, merges them
     * per month with the initial local snapshot, and pushes only months where
     * remote data is missing or behind.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param snapshot initial local snapshot captured before network calls
     * @return remote partitions to merge locally and expected merged snapshots
     * @throws SyncException if remote communication or payload validation fails
     * @throws AuthException if the session expires or closes during sync
     */
    private StatsSyncResult syncStatsRemotely(SyncSnapshot snapshot) throws SyncException, AuthException {
        Map<YearMonth, Map<LocalDate, DailyStats>> remotePartitions = normalizeRemoteStats(
                remoteSyncGateway.pullAllStats());
        Set<YearMonth> allMonths = new TreeSet<>(snapshot.statsPartitions().keySet());
        allMonths.addAll(remotePartitions.keySet());

        Map<YearMonth, Map<LocalDate, DailyStats>> pulledPartitions = new TreeMap<>();
        Map<YearMonth, Map<LocalDate, DailyStats>> syncedPartitions = new TreeMap<>();
        for (YearMonth month : allMonths) {
            Map<LocalDate, DailyStats> local = snapshot.statsPartitions().getOrDefault(month, Map.of());
            Map<LocalDate, DailyStats> remote = remotePartitions.getOrDefault(month, Map.of());
            Map<LocalDate, DailyStats> merged = mergePartitionMaps(local, remote);
            if (merged.isEmpty()) {
                continue;
            }
            if (!merged.equals(remote)) {
                ensureActiveSession(snapshot);
                remoteSyncGateway.pushStatsPartition(month, merged);
            }
            if (!merged.equals(local)) {
                pulledPartitions.put(month, remote);
            }
            syncedPartitions.put(month, merged);
        }
        return new StatsSyncResult(pulledPartitions, syncedPartitions);
    }

    /**
     * Validates remote statistics partitions upfront and removes empty entries.
     *
     * @param rawRemote raw map returned by {@link RemoteSyncGateway#pullAllStats()}
     * @return immutable chronologically ordered map of non-empty remote partitions
     * @throws SyncException if any month, date, or value violates partition rules
     */
    private static Map<YearMonth, Map<LocalDate, DailyStats>> normalizeRemoteStats(
            Map<YearMonth, Map<LocalDate, DailyStats>> rawRemote) throws SyncException {
        if (rawRemote == null || rawRemote.isEmpty()) {
            return Map.of();
        }
        Map<YearMonth, Map<LocalDate, DailyStats>> normalized = new TreeMap<>();
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> entry : rawRemote.entrySet()) {
            YearMonth month = entry.getKey();
            if (month == null) {
                throw new SyncException(ErrorCode.SYNC_FAILED, "Remote stats contains a null month key");
            }
            Map<LocalDate, DailyStats> normalizedMonth = normalizeRemoteMonth(month, entry.getValue());
            if (!normalizedMonth.isEmpty()) {
                normalized.put(month, normalizedMonth);
            }
        }
        return Collections.unmodifiableMap(normalized);
    }

    /**
     * Validates a single remote monthly partition and discards empty daily records.
     *
     * @param month   expected {@link YearMonth} key
     * @param rawDays raw daily statistics map for {@code month}
     * @return immutable sorted map of valid non-empty days
     * @throws SyncException if any entry is null or falls outside {@code month}
     */
    private static Map<LocalDate, DailyStats> normalizeRemoteMonth(YearMonth month, Map<LocalDate, DailyStats> rawDays)
            throws SyncException {
        if (rawDays == null || rawDays.isEmpty()) {
            return Map.of();
        }
        Map<LocalDate, DailyStats> normalized = new TreeMap<>();
        for (Map.Entry<LocalDate, DailyStats> entry : rawDays.entrySet()) {
            LocalDate date = entry.getKey();
            DailyStats stats = entry.getValue();
            if (date == null || stats == null) {
                throw new SyncException(ErrorCode.SYNC_FAILED, "Remote stats contains null entry in month " + month);
            }
            if (!YearMonth.from(date).equals(month)) {
                throw new SyncException(ErrorCode.SYNC_FAILED,
                        "Remote stats date " + date + " does not belong to month " + month);
            }
            if (!stats.isEmpty()) {
                normalized.put(date, stats);
            }
        }
        return normalized.isEmpty() ? Map.of() : Collections.unmodifiableMap(normalized);
    }

    /**
     * Computes an idempotent, chronologically ordered merge of two monthly
     * statistics maps using {@link DailyStats#merge(DailyStats)}.
     *
     * @param base     baseline partition map
     * @param incoming partition map to merge into {@code base}
     * @return immutable merged partition map
     * @throws SyncException if merging daily counters overflows
     */
    private static Map<LocalDate, DailyStats> mergePartitionMaps(Map<LocalDate, DailyStats> base,
            Map<LocalDate, DailyStats> incoming) throws SyncException {
        Map<LocalDate, DailyStats> merged = new TreeMap<>(base);
        try {
            for (Map.Entry<LocalDate, DailyStats> entry : incoming.entrySet()) {
                merged.merge(entry.getKey(), entry.getValue(), DailyStats::merge);
            }
        } catch (IllegalArgumentException e) {
            throw new SyncException(ErrorCode.SYNC_FAILED, "Unable to merge daily statistics partition", e);
        }
        return merged.isEmpty() ? Map.of() : Collections.unmodifiableMap(merged);
    }

    /**
     * Persists merged statistics partitions locally before mutating
     * {@link StudyStats} in memory, and clears dirty flags only for partitions that
     * did not change concurrently during network I/O.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param studyStats  active study statistics aggregate
     * @param statsResult remote statistics results collected outside the lock
     * @param outcome     commit outcome accumulator
     * @throws StorageException if saving a local monthly partition fails
     * @throws SyncException    if merging into live statistics overflows
     */
    private void applySyncedStats(StudyStats studyStats, StatsSyncResult statsResult, CommitOutcome outcome)
            throws StorageException, SyncException {
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> entry : statsResult.pulledPartitions().entrySet()) {
            YearMonth month = entry.getKey();
            Map<LocalDate, DailyStats> currentLive = studyStats.getPartition(month);
            Map<LocalDate, DailyStats> merged = mergePartitionMaps(currentLive, entry.getValue());
            if (!merged.equals(currentLive)) {
                localRepository.saveStatsPartition(month, merged);
                studyStats.mergePartition(month, entry.getValue());
                outcome.recordStatsUpdated();
            }
        }
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> entry : statsResult.syncedPartitions().entrySet()) {
            if (studyStats.getPartition(entry.getKey()).equals(entry.getValue())) {
                studyStats.markPartitionSynced(entry.getKey());
            }
        }
    }

    /**
     * Checks whether a deck was locally created, deleted, or modified after the
     * initial sync snapshot was taken.
     *
     * @param workspace current active workspace
     * @param snapshot  initial sync snapshot
     * @param deckId    deck identifier to check
     * @return {@code true} if local state changed concurrently during network I/O
     */
    private static boolean isModifiedSinceSnapshot(Workspace workspace, SyncSnapshot snapshot, String deckId) {
        LocalDeckState prevDeck = snapshot.decks().get(deckId);
        Optional<Deck> currentDeckOpt = workspace.findDeck(deckId);
        if (prevDeck != null) {
            return currentDeckOpt.isEmpty() || !currentDeckOpt.get().getUpdatedAt().equals(prevDeck.updatedAt());
        }
        if (currentDeckOpt.isPresent()) {
            return true;
        }
        Instant prevDeleted = snapshot.tombstones().get(deckId);
        Instant currentDeleted = workspace.getDeletedDeckTombstones().get(deckId);
        return !Objects.equals(prevDeleted, currentDeleted);
    }

    /**
     * Produces a detached thread-safe snapshot copy of a local deck under the
     * session lock before uploading it over the network.
     *
     * @param snapshot initial sync snapshot identifying the active session
     * @param deckId   identifier of the deck to clone
     * @return an {@link Optional} containing the cloned deck, or empty if deleted
     *         concurrently
     * @throws AuthException if the session was closed or replaced during sync
     */
    private Optional<Deck> copyDeckForPush(SyncSnapshot snapshot, String deckId) throws AuthException {
        synchronized (appSession) {
            ensureActiveSession(snapshot);
            Optional<Deck> deckOpt = snapshot.workspace().findDeck(deckId);
            if (deckOpt.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(deckOpt.get().copySnapshot());
        }
    }

    private void ensureActiveSession(SyncSnapshot snapshot) throws AuthException {
        if (!appSession.isActiveSession(snapshot.workspace(), snapshot.studyStats())) {
            throw new AuthException(ErrorCode.AUTH_SESSION_EXPIRED, "Session closed during synchronization");
        }
    }

    private record LocalDeckState(Instant updatedAt, Instant lastSyncedAt, boolean unsynced) {
    }

    private record SyncSnapshot(Workspace workspace, StudyStats studyStats, Map<String, LocalDeckState> decks,
            Map<String, Instant> tombstones, UserPreferences preferences, boolean preferencesDirty,
            Map<YearMonth, Map<LocalDate, DailyStats>> statsPartitions) {
    }

    private record SyncPlan(List<String> decksToPush, Map<String, Instant> deletionsToPush, List<String> decksToPull,
            Map<String, Instant> remoteDeletionsToApply, List<String> tombstonesToAck) {
        private SyncPlan() {
            this(new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>());
        }
    }

    private record RemoteExecutionResult(Map<String, Instant> pushedDecks, List<String> tombstonesToAck,
            List<Deck> pulledDecks, Map<String, Instant> remoteDeletions, UserPreferences updatedPreferences,
            StatsSyncResult statsResult) {
    }

    private record StatsSyncResult(Map<YearMonth, Map<LocalDate, DailyStats>> pulledPartitions,
            Map<YearMonth, Map<LocalDate, DailyStats>> syncedPartitions) {
    }

    private static final class CommitOutcome {
        private int pushedCount;
        private int pulledCount;
        private int deletedCount;
        private boolean preferencesChanged;
        private boolean localMutations;
        private int statsUpdatedCount;

        private void recordPushed() {
            pushedCount++;
            localMutations = true;
        }

        private void recordPulled() {
            pulledCount++;
            localMutations = true;
        }

        private void recordDeleted() {
            deletedCount++;
            localMutations = true;
        }

        private void recordPreferencesChanged() {
            preferencesChanged = true;
            localMutations = true;
        }

        private void recordLocalMutation() {
            localMutations = true;
        }

        private void recordStatsUpdated() {
            statsUpdatedCount++;
            localMutations = true;
        }
    }
}