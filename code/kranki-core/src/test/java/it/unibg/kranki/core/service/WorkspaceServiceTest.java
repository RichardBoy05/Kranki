package it.unibg.kranki.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.dto.PreferencesView;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.fake.FakeLocalRepository;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.observer.WorkspaceEvent;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.observer.WorkspaceObserver;
import it.unibg.kranki.core.types.AppLanguage;

/**
 * Orchestration unit tests for {@link WorkspaceService} covering observer
 * delegation, preferences reads, pull-based save-before-notify ordering, no-op
 * suppression, and storage failure handling.
 *
 * <p>
 * Requirements: REQ-02, REQ-20.
 * </p>
 */
class WorkspaceServiceTest {

    private AppSession appSession;
    private WorkspaceNotifier notifier;
    private FakeLocalRepository localRepository;
    private WorkspaceService workspaceService;

    @BeforeEach
    void setUp() {
        appSession = new AppSession();
        notifier = new WorkspaceNotifier();
        localRepository = new FakeLocalRepository();
        workspaceService = new WorkspaceService(appSession, notifier, localRepository);
    }

    /**
     * Verifies that observer registration and removal delegate cleanly to the
     * shared {@link WorkspaceNotifier}.
     */
    @Test
    void observerSubscriptionDelegatesAddAndRemove() {
        List<WorkspaceEvent> received = new ArrayList<>();
        WorkspaceObserver observer = received::add;

        workspaceService.addObserver(observer);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED);
        workspaceService.removeObserver(observer);
        notifier.notifyObservers(WorkspaceEventType.PREFERENCES_CHANGED);

        assertEquals(1, received.size());
        assertEquals(WorkspaceEventType.DECKS_CHANGED, received.getFirst().type());
    }

    /**
     * Verifies that reading preferences reflects the active workspace and fails
     * when no session is open.
     *
     * <p>
     * Requirements: REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-20: getPreferences reads active workspace and requires open session")
    void getPreferencesReturnsCurrentProjectionAndRequiresActiveSession() {
        assertThrows(IllegalStateException.class, workspaceService::getPreferences);

        UserPreferences initial = new UserPreferences(LocalTime.of(6, 15), AppLanguage.EN, true);
        appSession.open("user@unibg.it", new Workspace(initial), StudyStats.empty());

        PreferencesView view = workspaceService.getPreferences();
        assertEquals(AppLanguage.EN, view.language());
        assertEquals(LocalTime.of(6, 15), view.rolloverTime());
        assertTrue(view.autoBuryNewCards());
    }

    /**
     * Verifies that updating preferences truncates seconds, persists to local
     * storage and marks preferences dirty before firing the global
     * {@link WorkspaceEventType#PREFERENCES_CHANGED} notification.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20: updatePreferences persists and marks dirty before notifying")
    void updatePreferencesPersistsMarksDirtyAndNotifiesAfterSave() throws Exception {
        appSession.open("user@unibg.it", new Workspace(), StudyStats.empty());
        AtomicBoolean verifiedInsideObserver = new AtomicBoolean(false);
        UserPreferences expected = new UserPreferences(LocalTime.of(5, 30), AppLanguage.EN, true);

        // Assert storage and in-memory state from inside the observer to enforce Pull
        // ordering.
        workspaceService.addObserver(event -> {
            assertEquals(WorkspaceEventType.PREFERENCES_CHANGED, event.type());
            assertNull(event.deckId());
            assertEquals(expected, localRepository.getSavedPreferences().orElseThrow());
            assertTrue(appSession.hasUnsyncedPreferences());
            assertEquals(AppLanguage.EN, workspaceService.getPreferences().language());
            verifiedInsideObserver.set(true);
        });

        workspaceService.updatePreferences(AppLanguage.EN, LocalTime.of(5, 30, 45), true);

        assertTrue(verifiedInsideObserver.get());
        assertEquals(1, localRepository.getSavePreferencesCalls());
        assertEquals(LocalTime.of(5, 30), workspaceService.getPreferences().rolloverTime());
    }

    /**
     * Ensures saving preferences identical to the active ones triggers neither
     * persistence, dirty marking, nor observer notifications.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20: unchanged preferences skip save and notification")
    void updatePreferencesSkipsSaveAndNotificationWhenUnchanged() throws Exception {
        UserPreferences current = new UserPreferences();
        appSession.open("user@unibg.it", new Workspace(current), StudyStats.empty());
        List<WorkspaceEvent> events = new ArrayList<>();
        workspaceService.addObserver(events::add);

        workspaceService.updatePreferences(current.getLanguage(), current.getRolloverTime(),
                current.isAutoBuryNewCards());

        assertEquals(0, localRepository.getSavePreferencesCalls());
        assertFalse(appSession.hasUnsyncedPreferences());
        assertTrue(events.isEmpty());
    }

    /**
     * Ensures a storage write failure leaves active preferences unchanged, keeps
     * the dirty flag clear, and suppresses observer notifications.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20: failed preference save preserves previous state")
    void updatePreferencesPreservesPreviousStateWhenStorageFails() {
        UserPreferences initial = new UserPreferences();
        appSession.open("user@unibg.it", new Workspace(initial), StudyStats.empty());
        localRepository.setSavePreferencesFailure(new StorageException(ErrorCode.STORAGE_WRITE_FAILED, "Disk full"));
        List<WorkspaceEvent> events = new ArrayList<>();
        workspaceService.addObserver(events::add);

        StorageException failure = assertThrows(StorageException.class,
                () -> workspaceService.updatePreferences(AppLanguage.EN, LocalTime.of(7, 0), true));

        assertEquals(ErrorCode.STORAGE_WRITE_FAILED, failure.getErrorCode());
        assertEquals(initial, appSession.requireWorkspace().getPreferences());
        assertFalse(appSession.hasUnsyncedPreferences());
        assertTrue(events.isEmpty());
    }
}
