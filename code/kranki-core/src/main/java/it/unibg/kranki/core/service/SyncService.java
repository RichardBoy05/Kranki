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
 * between the active {@link Workspace}, {@link StudyStats},
 * {@link LocalRepository}, and {@link RemoteSyncGateway}.
 *
 * <p>
 * Network calls execute outside the {@link AppSession} monitor to avoid
 * blocking UI queries, using a temporary Last-Write-Wins strategy on concurrent
 * deck timestamp divergences and an idempotent day-by-day merge for monthly
 * study statistics partitions.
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
     * @param appSession        shared session holding the active workspace and
     *                          study statistics
     * @param notifier          shared workspace event broadcaster
     * @param localRepository   port for persisting synchronized decks, preferences,
     *                          and study statistics partitions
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
     * Computes the current synchronization state of the active workspace and study
     * statistics relative to their last synchronized state.
     *
     * @return {@link SyncStatus#PENDING_CHANGES} if any deck, deletion tombstone,
     *         or statistics partition has unsynchronized changes, otherwise
     *         {@link SyncStatus#SYNCED}
     */
    public SyncStatus getSyncStatus() {
        synchronized (appSession) {
            if (!appSession.isAuthenticated()) {
                return SyncStatus.SYNCED;
            }
            Workspace workspace = appSession.requireWorkspace();
            StudyStats studyStats = appSession.requireStudyStats();
            if (!workspace.getDeletedDeckTombstones().isEmpty() || studyStats.hasUnsyncedPartitions()) {
                return SyncStatus.PENDING_CHANGES;
            }
            boolean hasDirtyDeck = workspace.getDecks().stream().anyMatch(Deck::hasUnsyncedChanges);
            return hasDirtyDeck ? SyncStatus.PENDING_CHANGES : SyncStatus.SYNCED;
        }
    }

    /**
     * Synchronizes local workspace decks, deletion tombstones, preferences, and
     * monthly study statistics partitions with the remote repository, persists all
     * local updates, and notifies workspace observers outside synchronization
     * locks.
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
                "Remote synchronization completed (pushed={}, pulled={}, deleted={}, prefsUpdated={}, statsPartitionsUpdated={})",
                outcome.pushedCount, outcome.pulledCount, outcome.deletedCount, outcome.preferencesChanged,
                outcome.statsUpdatedCount);
        return getSyncStatus();
    }

    /**
     * Captures a lightweight consistent snapshot of the active workspace and study
     * statistics partitions under the session lock.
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
            return new SyncSnapshot(workspace, studyStats, Map.copyOf(deckStates), workspace.getDeletedDeckTombstones(),
                    workspace.getPreferences(), captureStatsSnapshot(studyStats));
        }
    }

    /**
     * Extracts an immutable snapshot of all monthly study-statistics partitions
     * currently stored in {@code studyStats}.
     *
     * @param studyStats active study statistics aggregate
     * @return immutable map of month to immutable daily statistics map
     */
    private static Map<YearMonth, Map<LocalDate, DailyStats>> captureStatsSnapshot(StudyStats studyStats) {
        Map<YearMonth, Map<LocalDate, DailyStats>> partitions = new LinkedHashMap<>();
        for (YearMonth month : studyStats.getAvailableMonths()) {
            partitions.put(month, studyStats.getPartition(month));
        }
        return Map.copyOf(partitions);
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
        UserPreferences preferencesToApply = syncPreferencesRemotely(snapshot.preferences());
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
     * remote storage is empty or local preferences differ from defaults, and
     * returning remote preferences when local still holds defaults.
     *
     * @param localPrefs local preferences from the initial snapshot
     * @return remote {@link UserPreferences} to apply locally, or {@code null}
     * @throws SyncException if remote communication fails
     * @throws AuthException if authentication fails
     */
    private UserPreferences syncPreferencesRemotely(UserPreferences localPrefs) throws SyncException, AuthException {
        Optional<UserPreferences> remotePrefsOpt = remoteSyncGateway.pullPreferences();
        if (remotePrefsOpt.isEmpty()) {
            remoteSyncGateway.pushPreferences(localPrefs);
            return null;
        }
        UserPreferences remotePrefs = remotePrefsOpt.get();
        if (remotePrefs.equals(localPrefs)) {
            return null;
        }
        if (localPrefs.equals(new UserPreferences())) {
            return remotePrefs;
        }
        remoteSyncGateway.pushPreferences(localPrefs);
        return null;
    }

    /**
     * Synchronizes all local and remote monthly study-statistics partitions outside
     * the session lock using an idempotent day-by-day merge.
     *
     * @param snapshot local snapshot captured at the start of sync
     * @return remote partitions to merge locally and synchronized partition states
     * @throws SyncException if remote communication or partition validation fails
     * @throws AuthException if the session expires or closes during sync
     */
    private StatsSyncResult syncStatsRemotely(SyncSnapshot snapshot) throws SyncException, AuthException {
        ensureActiveSession(snapshot);
        Set<YearMonth> remoteMonths = normalizeRemoteMonths(remoteSyncGateway.fetchRemoteStatsMonths());
        Map<YearMonth, Map<LocalDate, DailyStats>> localPartitions = snapshot.statsPartitions();
        Set<YearMonth> allMonths = new TreeSet<>(localPartitions.keySet());
        allMonths.addAll(remoteMonths);

        Map<YearMonth, Map<LocalDate, DailyStats>> pulledPartitions = new LinkedHashMap<>();
        Map<YearMonth, Map<LocalDate, DailyStats>> syncedPartitions = new LinkedHashMap<>();
        for (YearMonth month : allMonths) {
            ensureActiveSession(snapshot);
            boolean existsRemotely = remoteMonths.contains(month);
            Map<LocalDate, DailyStats> localPartition = localPartitions.getOrDefault(month, Map.of());
            syncSingleStatsMonth(month, localPartition, existsRemotely, pulledPartitions, syncedPartitions);
        }
        return new StatsSyncResult(pulledPartitions, syncedPartitions);
    }

    /**
     * Validates the set of remote monthly partition keys downloaded from
     * {@link RemoteSyncGateway}, rejecting {@code null} entries with
     * {@link SyncException}.
     *
     * @param rawMonths raw set returned by {@link RemoteSyncGateway}
     * @return unmodifiable sorted set of non-null {@link YearMonth} keys
     * @throws SyncException if {@code rawMonths} contains any {@code null} element
     */
    private static Set<YearMonth> normalizeRemoteMonths(Set<YearMonth> rawMonths) throws SyncException {
        if (rawMonths == null || rawMonths.isEmpty()) {
            return Set.of();
        }
        Set<YearMonth> normalized = new TreeSet<>();
        for (YearMonth month : rawMonths) {
            if (month == null) {
                throw new SyncException(ErrorCode.SYNC_FAILED, "Remote study statistics index contains a null month");
            }
            normalized.add(month);
        }
        return Collections.unmodifiableSet(normalized);
    }

    /**
     * Synchronizes a single monthly study-statistics partition between local
     * snapshot and remote storage.
     *
     * @param month            partition month
     * @param localPartition   local snapshot entries for {@code month}
     * @param existsRemotely   whether {@code month} is present on remote storage
     * @param pulledPartitions accumulator for remote partitions needing local merge
     * @param syncedPartitions accumulator for expected post-sync partition contents
     * @throws SyncException if remote I/O or remote payload validation fails
     * @throws AuthException if authentication fails
     */
    private void syncSingleStatsMonth(YearMonth month, Map<LocalDate, DailyStats> localPartition,
            boolean existsRemotely, Map<YearMonth, Map<LocalDate, DailyStats>> pulledPartitions,
            Map<YearMonth, Map<LocalDate, DailyStats>> syncedPartitions) throws SyncException, AuthException {
        if (!existsRemotely) {
            if (!localPartition.isEmpty()) {
                remoteSyncGateway.pushStatsPartition(month, localPartition);
                syncedPartitions.put(month, localPartition);
            }
            return;
        }
        Map<LocalDate, DailyStats> remotePartition = normalizeRemotePartition(month,
                remoteSyncGateway.pullStatsPartition(month));
        if (localPartition.isEmpty()) {
            if (!remotePartition.isEmpty()) {
                pulledPartitions.put(month, remotePartition);
                syncedPartitions.put(month, remotePartition);
            }
            return;
        }
        Map<LocalDate, DailyStats> merged = mergePartitionMaps(localPartition, remotePartition);
        if (!merged.equals(remotePartition)) {
            remoteSyncGateway.pushStatsPartition(month, merged);
        }
        if (!merged.equals(localPartition)) {
            pulledPartitions.put(month, remotePartition);
        }
        syncedPartitions.put(month, merged);
    }

    /**
     * Validates and normalizes a monthly partition downloaded from remote storage,
     * ensuring every date belongs to {@code month} and omitting empty records.
     *
     * @param month expected partition month
     * @param raw   raw map returned by {@link RemoteSyncGateway}
     * @return immutable chronologically ordered map of valid non-empty daily stats
     * @throws SyncException if remote entries are null or fall outside
     *                       {@code month}
     */
    private static Map<LocalDate, DailyStats> normalizeRemotePartition(YearMonth month, Map<LocalDate, DailyStats> raw)
            throws SyncException {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<LocalDate, DailyStats> normalized = new TreeMap<>();
        for (Map.Entry<LocalDate, DailyStats> entry : raw.entrySet()) {
            LocalDate date = entry.getKey();
            DailyStats stats = entry.getValue();
            if (date == null || stats == null || !YearMonth.from(date).equals(month)) {
                throw new SyncException(ErrorCode.SYNC_FAILED,
                        "Invalid remote study statistics entry in partition " + month);
            }
            if (!stats.isEmpty()) {
                normalized.put(date, stats);
            }
        }
        return Collections.unmodifiableMap(normalized);
    }

    /**
     * Produces the pure, idempotent day-by-day merge of a local and a remote
     * monthly statistics partition.
     *
     * @param localPartition  local daily entries
     * @param remotePartition normalized remote daily entries
     * @return immutable chronologically ordered merged partition
     */
    private static Map<LocalDate, DailyStats> mergePartitionMaps(Map<LocalDate, DailyStats> localPartition,
            Map<LocalDate, DailyStats> remotePartition) {
        Map<LocalDate, DailyStats> merged = new TreeMap<>(localPartition);
        for (Map.Entry<LocalDate, DailyStats> entry : remotePartition.entrySet()) {
            merged.merge(entry.getKey(), entry.getValue(), DailyStats::merge);
        }
        return Collections.unmodifiableMap(merged);
    }

    /**
     * Validates pulled deck names upfront and applies remote outcomes to the active
     * workspace and study statistics under the session lock, applying remote
     * deletions before pulled decks and persisting local files before mutating the
     * workspace whenever feasible.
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
            StudyStats studyStats = snapshot.studyStats();

            validatePulledDeckNames(workspace, snapshot, result);

            markAndSavePushedDecks(workspace, result.pushedDecks(), outcome);
            acknowledgeConfirmedTombstones(workspace, snapshot.tombstones(), result.tombstonesToAck(), outcome);
            applyRemoteDeletions(workspace, snapshot, result.remoteDeletions(), outcome);
            applyPulledDecks(workspace, snapshot, result.pulledDecks(), outcome);
            applyPulledPreferences(workspace, snapshot.preferences(), result.updatedPreferences(), outcome);
            applySyncedStats(studyStats, result.statsResult(), outcome);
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

    private void applyPulledPreferences(Workspace workspace, UserPreferences snapshotPrefs, UserPreferences remotePrefs,
            CommitOutcome outcome) throws StorageException {
        if (remotePrefs == null || !workspace.getPreferences().equals(snapshotPrefs)) {
            return;
        }
        localRepository.savePreferences(remotePrefs);
        workspace.updatePreferences(remotePrefs);
        outcome.recordPreferencesChanged();
    }

    /**
     * Merges pulled monthly statistics partitions into the live {@link StudyStats}
     * aggregate, persisting each modified partition locally before mutating
     * in-memory state, and marks synchronized partitions clean only when no
     * concurrent local review modified them during network I/O.
     *
     * @param studyStats  active study statistics aggregate
     * @param statsResult remote statistics sync results
     * @param outcome     accumulator recording updated partition counts
     * @throws StorageException if saving a merged partition fails
     */
    private void applySyncedStats(StudyStats studyStats, StatsSyncResult statsResult, CommitOutcome outcome)
            throws StorageException {
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> entry : statsResult.pulledPartitions().entrySet()) {
            YearMonth month = entry.getKey();
            Map<LocalDate, DailyStats> current = studyStats.getPartition(month);
            Map<LocalDate, DailyStats> merged = mergePartitionMaps(current, entry.getValue());
            if (!merged.equals(current)) {
                localRepository.saveStatsPartition(month, merged);
                studyStats.mergePartition(month, entry.getValue());
                outcome.recordStatsUpdated();
            }
        }
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> entry : statsResult.syncedPartitions().entrySet()) {
            YearMonth month = entry.getKey();
            if (studyStats.getPartition(month).equals(entry.getValue())) {
                studyStats.markPartitionSynced(month);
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
            Map<String, Instant> tombstones, UserPreferences preferences,
            Map<YearMonth, Map<LocalDate, DailyStats>> statsPartitions) {
    }

    private record SyncPlan(List<String> decksToPush, Map<String, Instant> deletionsToPush, List<String> decksToPull,
            Map<String, Instant> remoteDeletionsToApply, List<String> tombstonesToAck) {
        private SyncPlan() {
            this(new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>());
        }
    }

    private record StatsSyncResult(Map<YearMonth, Map<LocalDate, DailyStats>> pulledPartitions,
            Map<YearMonth, Map<LocalDate, DailyStats>> syncedPartitions) {
    }

    private record RemoteExecutionResult(Map<String, Instant> pushedDecks, List<String> tombstonesToAck,
            List<Deck> pulledDecks, Map<String, Instant> remoteDeletions, UserPreferences updatedPreferences,
            StatsSyncResult statsResult) {
    }

    private static final class CommitOutcome {
        private int pushedCount;
        private int pulledCount;
        private int deletedCount;
        private boolean preferencesChanged;
        private int statsUpdatedCount;
        private boolean localMutations;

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

        private void recordStatsUpdated() {
            statsUpdatedCount++;
            localMutations = true;
        }

        private void recordLocalMutation() {
            localMutations = true;
        }
    }
}