package it.unibg.kranki.core.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.exception.ValidationException;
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
     * Computes the current synchronization state of the active workspace relative
     * to its last synchronized state.
     *
     * @return {@link SyncStatus#PENDING_CHANGES} if any deck or deletion tombstone
     *         has unsynchronized changes, otherwise {@link SyncStatus#SYNCED}
     */
    public SyncStatus getSyncStatus() {
        synchronized (appSession) {
            if (!appSession.isAuthenticated()) {
                return SyncStatus.SYNCED;
            }
            Workspace workspace = appSession.requireWorkspace();
            if (!workspace.getDeletedDeckTombstones().isEmpty()) {
                return SyncStatus.PENDING_CHANGES;
            }
            boolean hasDirtyDeck = workspace.getDecks().stream().anyMatch(Deck::hasUnsyncedChanges);
            return hasDirtyDeck ? SyncStatus.PENDING_CHANGES : SyncStatus.SYNCED;
        }
    }

    /**
     * Synchronizes local workspace decks, deletion tombstones, and preferences with
     * the remote repository, persists all local updates, and notifies workspace
     * observers outside synchronization locks.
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
        LOG.info("Remote synchronization completed (pushed={}, pulled={}, deleted={}, prefsUpdated={})",
                outcome.pushedCount, outcome.pulledCount, outcome.deletedCount, outcome.preferencesChanged);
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
            return new SyncSnapshot(workspace, studyStats, Map.copyOf(deckStates), workspace.getDeletedDeckTombstones(),
                    workspace.getPreferences());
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
        UserPreferences preferencesToApply = syncPreferencesRemotely(snapshot.preferences());
        return new RemoteExecutionResult(pushedDecks, plan.tombstonesToAck(), pulledDecks,
                plan.remoteDeletionsToApply(), preferencesToApply);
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
            Map<String, Instant> tombstones, UserPreferences preferences) {
    }

    private record SyncPlan(List<String> decksToPush, Map<String, Instant> deletionsToPush, List<String> decksToPull,
            Map<String, Instant> remoteDeletionsToApply, List<String> tombstonesToAck) {
        private SyncPlan() {
            this(new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>());
        }
    }

    private record RemoteExecutionResult(Map<String, Instant> pushedDecks, List<String> tombstonesToAck,
            List<Deck> pulledDecks, Map<String, Instant> remoteDeletions, UserPreferences updatedPreferences) {
    }

    private static final class CommitOutcome {
        private int pushedCount;
        private int pulledCount;
        private int deletedCount;
        private boolean preferencesChanged;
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

        private void recordLocalMutation() {
            localMutations = true;
        }
    }
}