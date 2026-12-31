package it.unibg.kranki.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.exception.AuthException;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.SyncException;
import it.unibg.kranki.core.fake.FakeLocalRepository;
import it.unibg.kranki.core.fake.FakeRemoteSyncGateway;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.observer.WorkspaceEvent;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.types.AppLanguage;
import it.unibg.kranki.core.types.ReviewRating;
import it.unibg.kranki.core.types.SyncStatus;

/**
 * Orchestration unit tests for {@link SyncService} covering sync-status
 * detection, bidirectional push/pull, temporary Last-Write-Wins resolution,
 * deletion tombstones, name collision rejection, preferences alignment,
 * idempotent statistics merging, and session/network safety.
 *
 * <p>
 * Requirements: REQ-02, REQ-20, REQ-21, REQ-22.
 * </p>
 */
class SyncServiceTest {

    private static final Instant T1 = Instant.parse("2026-10-15T09:00:00Z");
    private static final Instant T2 = Instant.parse("2026-10-15T10:00:00Z");
    private static final Instant T3 = Instant.parse("2026-10-15T11:00:00Z");

    private AppSession appSession;
    private WorkspaceNotifier notifier;
    private FakeLocalRepository localRepository;
    private FakeRemoteSyncGateway remoteGateway;
    private Workspace workspace;
    private StudyStats studyStats;
    private SyncService syncService;

    @BeforeEach
    void setUp() {
        appSession = new AppSession();
        notifier = new WorkspaceNotifier();
        localRepository = new FakeLocalRepository();
        remoteGateway = new FakeRemoteSyncGateway();
        workspace = new Workspace();
        studyStats = StudyStats.empty();
        appSession.open("user@unibg.it", workspace, studyStats);
        syncService = new SyncService(appSession, notifier, localRepository, remoteGateway);
    }

    /**
     * Verifies that sync status reports pending changes for each dirty source
     * (deck, deletion tombstone, preferences flag, and statistics partition).
     *
     * <p>
     * Requirements: REQ-02, REQ-20, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20, REQ-21: getSyncStatus detects all four dirty sources")
    void getSyncStatusReflectsDirtyDecksTombstonesPreferencesAndStats() throws Exception {
        appSession.close();
        assertEquals(SyncStatus.SYNCED, syncService.getSyncStatus());

        appSession.open("user@unibg.it", workspace, studyStats);
        Deck syncedDeck = Deck.restore("d1", "Clean", List.of(), T1, T1, null, false, 20, 0, null);
        workspace.addImportedDeck(syncedDeck);
        assertEquals(SyncStatus.SYNCED, syncService.getSyncStatus());

        // Dirty deck
        workspace.renameDeck("d1", "Modified", T2);
        assertEquals(SyncStatus.PENDING_CHANGES, syncService.getSyncStatus());
        syncedDeck.markSynced(T2);
        assertEquals(SyncStatus.SYNCED, syncService.getSyncStatus());

        // Deletion tombstone
        workspace.deleteDeck("d1", T3);
        assertEquals(SyncStatus.PENDING_CHANGES, syncService.getSyncStatus());
        workspace.acknowledgeDeletedDecks(List.of("d1"));
        assertEquals(SyncStatus.SYNCED, syncService.getSyncStatus());

        // Dirty preferences
        appSession.markPreferencesDirty();
        assertEquals(SyncStatus.PENDING_CHANGES, syncService.getSyncStatus());
        appSession.clearPreferencesDirty();
        assertEquals(SyncStatus.SYNCED, syncService.getSyncStatus());

        // Dirty study statistics partition
        LocalDate day = LocalDate.of(2026, 10, 15);
        studyStats.recordReview(day, ReviewRating.GOOD, 1_000L, true);
        assertEquals(SyncStatus.PENDING_CHANGES, syncService.getSyncStatus());
        studyStats.markPartitionSynced(YearMonth.from(day));
        assertEquals(SyncStatus.SYNCED, syncService.getSyncStatus());
    }

    /**
     * Verifies bidirectional push/pull synchronization persists
     * {@code lastSyncedAt} before notifying observers and turns a subsequent sync
     * into a no-op.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: synchronize pushes/pulls decks and skips redundant second sync")
    void synchronizePushesLocalDecksPullsNewRemoteAndBecomesNoOpWhenAligned() throws Exception {
        Deck localOnly = Deck.restore("local-id", "Local", List.of(), T1, null, null, false, 20, 0, null);
        Deck remoteOnly = Deck.restore("remote-id", "Remote", List.of(), T2, null, null, false, 20, 0, null);
        workspace.addImportedDeck(localOnly);
        remoteGateway.seedRemoteDeck(remoteOnly);

        AtomicBoolean verifiedInsideObserver = new AtomicBoolean(false);
        notifier.addObserver(event -> {
            assertEquals(WorkspaceEventType.WORKSPACE_SYNCED, event.type());
            assertEquals(T1, localRepository.getSavedDeck("local-id").orElseThrow().getLastSyncedAt().orElseThrow());
            assertEquals(T2, localRepository.getSavedDeck("remote-id").orElseThrow().getLastSyncedAt().orElseThrow());
            verifiedInsideObserver.set(true);
        });

        SyncStatus status = syncService.synchronize();

        assertEquals(SyncStatus.SYNCED, status);
        assertTrue(verifiedInsideObserver.get());
        assertTrue(remoteGateway.getRemoteDeck("local-id").isPresent());
        assertTrue(workspace.findDeck("remote-id").isPresent());
        assertEquals(List.of("local-id"), remoteGateway.getPushedDeckIds());
        assertEquals(List.of("remote-id"), remoteGateway.getPulledDeckIds());

        // Second sync with no changes must not re-upload or re-download anything.
        assertEquals(SyncStatus.SYNCED, syncService.synchronize());
        assertEquals(1, remoteGateway.getPushedDeckIds().size());
        assertEquals(1, remoteGateway.getPulledDeckIds().size());
    }

    /**
     * Verifies temporary Last-Write-Wins conflict resolution chooses the side with
     * the strictly newer timestamp when both local and remote decks diverged.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: synchronize resolves active divergences with Last-Write-Wins")
    void synchronizeResolvesActiveDivergenceWithLastWriteWins() throws Exception {
        // Deck A: remote wins (T3 > T2).
        workspace.addImportedDeck(Deck.restore("deck-a", "LocalOld", List.of(), T2, T1, null, false, 20, 0, null));
        remoteGateway.seedRemoteDeck(Deck.restore("deck-a", "RemoteNew", List.of(), T3, T1, null, false, 20, 0, null));

        // Deck B: local wins (T3 > T2).
        workspace.addImportedDeck(Deck.restore("deck-b", "LocalNew", List.of(), T3, T1, null, false, 20, 0, null));
        remoteGateway.seedRemoteDeck(Deck.restore("deck-b", "RemoteOld", List.of(), T2, T1, null, false, 20, 0, null));

        SyncStatus status = syncService.synchronize();

        assertEquals(SyncStatus.SYNCED, status);
        assertEquals("RemoteNew", workspace.getDeckOrThrow("deck-a").getName());
        assertEquals("LocalNew", workspace.getDeckOrThrow("deck-b").getName());
        assertEquals("LocalNew", remoteGateway.getRemoteDeck("deck-b").orElseThrow().getName());
        assertEquals("RemoteNew", remoteGateway.getRemoteDeck("deck-a").orElseThrow().getName());
    }

    /**
     * Verifies propagation of local deletions, application of remote deletions
     * without generating new local tombstones, and LWW retention when a local edit
     * is newer than a remote tombstone.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: synchronize propagates tombstones and respects LWW on deletions")
    void synchronizePropagatesLocalAndRemoteDeletionsAndClearsTombstones() throws Exception {
        // Local-only tombstone -> pushed and cleared locally.
        Deck toDeleteLocally = workspace.createDeck("DeletedLocally", T1);
        workspace.deleteDeck(toDeleteLocally.getId(), T2);

        // Clean local deck vs newer remote tombstone -> deleted locally without leaving
        // a tombstone.
        workspace.addImportedDeck(Deck.restore("del-remote", "Old", List.of(), T1, T1, null, false, 20, 0, null));
        remoteGateway.seedRemoteTombstone("del-remote", T2);

        // Local deck edited strictly after remote tombstone -> local wins and pushes
        // back.
        workspace.addImportedDeck(Deck.restore("kept-local", "Revived", List.of(), T3, T1, null, false, 20, 0, null));
        remoteGateway.seedRemoteTombstone("kept-local", T2);

        syncService.synchronize();

        assertTrue(remoteGateway.getPushedDeletions().containsKey(toDeleteLocally.getId()));
        assertTrue(localRepository.getRemovedTombstones().contains(toDeleteLocally.getId()));
        assertTrue(workspace.getDeletedDeckTombstones().isEmpty());

        assertTrue(workspace.findDeck("del-remote").isEmpty());
        assertTrue(localRepository.getDeletedDecks().isEmpty());

        assertTrue(workspace.findDeck("kept-local").isPresent());
        assertTrue(remoteGateway.getRemoteDeck("kept-local").isPresent());
        assertTrue(remoteGateway.getPushedDeckIds().contains("kept-local"));
    }

    /**
     * Ensures a case-insensitive name collision between different deck UUIDs is
     * rejected upfront before mutating the local workspace or local storage.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: synchronize rejects pulled name collisions without mutating workspace")
    void synchronizeRejectsPulledDeckNameCollisionWithoutMutatingWorkspace() throws Exception {
        workspace.addImportedDeck(Deck.restore("local-uuid", "Analisi", List.of(), T1, T1, null, false, 20, 0, null));
        remoteGateway
                .seedRemoteDeck(Deck.restore("remote-uuid", "analisi", List.of(), T2, null, null, false, 20, 0, null));

        SyncException failure = assertThrows(SyncException.class, syncService::synchronize);

        assertEquals(ErrorCode.SYNC_FAILED, failure.getErrorCode());
        assertEquals(1, workspace.getDecks().size());
        assertEquals("local-uuid", workspace.getDecks().getFirst().getId());
        assertEquals(0, localRepository.getSaveDeckCalls());
    }

    /**
     * Verifies preferences synchronization across pull-on-default, push-when-dirty,
     * and the documented compromise where customized local preferences override
     * differing remote values.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20: synchronize aligns preferences using dirty and default rules")
    void synchronizeAlignsPreferencesRespectingDirtyAndDefaultRules() throws Exception {
        UserPreferences remoteEn = new UserPreferences(LocalTime.of(6, 0), AppLanguage.EN, true);
        remoteGateway.seedRemotePreferences(remoteEn);
        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        // Local defaults and clean -> pulls remote preferences and notifies
        // PREFERENCES_CHANGED.
        syncService.synchronize();
        assertEquals(remoteEn, workspace.getPreferences());
        assertEquals(remoteEn, localRepository.getSavedPreferences().orElseThrow());
        assertFalse(appSession.hasUnsyncedPreferences());
        assertTrue(events.stream().anyMatch(e -> e.type() == WorkspaceEventType.PREFERENCES_CHANGED));

        // Explicit local edit back to defaults marked dirty -> pushes local instead of
        // pulling remote.
        events.clear();
        UserPreferences defaultPrefs = new UserPreferences();
        workspace.updatePreferences(defaultPrefs);
        appSession.markPreferencesDirty();

        syncService.synchronize();
        assertEquals(defaultPrefs, remoteGateway.getRemotePreferences().orElseThrow());
        assertFalse(appSession.hasUnsyncedPreferences());
        assertFalse(events.stream().anyMatch(e -> e.type() == WorkspaceEventType.PREFERENCES_CHANGED));

        // Customized local (not dirty) vs different remote -> local overrides remote.
        UserPreferences customLocal = new UserPreferences(LocalTime.of(5, 0), AppLanguage.IT, false);
        workspace.updatePreferences(customLocal);
        remoteGateway.seedRemotePreferences(new UserPreferences(LocalTime.of(7, 0), AppLanguage.EN, true));

        syncService.synchronize();
        assertEquals(customLocal, remoteGateway.getRemotePreferences().orElseThrow());
    }

    /**
     * Verifies idempotent monthly statistics merging: unchanged months are skipped,
     * remote-only months are pulled without pushing back, and divergent months are
     * merged with max/OR semantics and pushed once.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: synchronize merges stats partitions without redundant pushes")
    void synchronizeMergesStatsPartitionsIdempotentlyWithoutRedundantPushes() throws Exception {
        YearMonth aug = YearMonth.of(2026, 8);
        YearMonth sep = YearMonth.of(2026, 9);
        YearMonth oct = YearMonth.of(2026, 10);

        DailyStats augDay = new DailyStats(0, 1, 2, 0, 2_000L, true);
        studyStats.mergePartition(aug, Map.of(LocalDate.of(2026, 8, 10), augDay));
        remoteGateway.seedRemoteStatsPartition(aug, Map.of(LocalDate.of(2026, 8, 10), augDay));

        DailyStats sepDay = new DailyStats(1, 0, 0, 1, 1_500L, false);
        remoteGateway.seedRemoteStatsPartition(sep, Map.of(LocalDate.of(2026, 9, 5), sepDay));

        LocalDate octDate = LocalDate.of(2026, 10, 15);
        studyStats.mergePartition(oct, Map.of(octDate, new DailyStats(1, 0, 2, 0, 3_000L, false)));
        remoteGateway.seedRemoteStatsPartition(oct, Map.of(octDate, new DailyStats(3, 0, 1, 0, 2_000L, true)));

        syncService.synchronize();

        assertEquals(List.of(oct), remoteGateway.getPushedStatsMonths());
        assertEquals(sepDay, studyStats.getDailyStatsOrEmpty(LocalDate.of(2026, 9, 5)));
        DailyStats expectedMergedOct = new DailyStats(3, 0, 2, 0, 3_000L, true);
        assertEquals(expectedMergedOct, studyStats.getDailyStatsOrEmpty(octDate));
        assertEquals(expectedMergedOct, localRepository.getSavedStatsPartition(oct).get(octDate));
        assertFalse(studyStats.hasUnsyncedPartitions());
    }

    /**
     * Ensures closing the session while remote I/O is in flight aborts sync with
     * {@link ErrorCode#AUTH_SESSION_EXPIRED} without writing to local storage or
     * uploading decks.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: synchronize aborts safely if session closes during network I/O")
    void synchronizeAbortsSafelyWhenSessionClosesDuringNetworkCall() throws Exception {
        workspace.createDeck("Dirty", T1);
        remoteGateway.setOnFetchRemoteIndex(appSession::close);

        AuthException failure = assertThrows(AuthException.class, syncService::synchronize);

        assertEquals(ErrorCode.AUTH_SESSION_EXPIRED, failure.getErrorCode());
        assertEquals(0, localRepository.getSaveDeckCalls());
        assertTrue(remoteGateway.getPushedDeckIds().isEmpty());
    }

    /**
     * Ensures network failures propagate unchanged while preserving dirty local
     * state and pending sync status.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: synchronize propagates network errors without altering local state")
    void synchronizePropagatesNetworkFailureWithoutMutatingLocalState() throws Exception {
        Deck dirty = workspace.createDeck("Dirty", T1);
        remoteGateway.setSyncFailure(new SyncException(ErrorCode.NETWORK_UNAVAILABLE, "Offline"));

        SyncException failure = assertThrows(SyncException.class, syncService::synchronize);

        assertEquals(ErrorCode.NETWORK_UNAVAILABLE, failure.getErrorCode());
        assertEquals(SyncStatus.PENDING_CHANGES, syncService.getSyncStatus());
        assertTrue(dirty.hasUnsyncedChanges());
        assertEquals(0, localRepository.getSaveDeckCalls());
    }
}
