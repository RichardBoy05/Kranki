package it.unibg.kranki.core.service;

import java.time.LocalTime;
import java.util.Objects;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.PreferencesView;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.observer.WorkspaceObserver;
import it.unibg.kranki.core.port.LocalRepository;
import it.unibg.kranki.core.types.AppLanguage;

/**
 * Application service facade exposing global workspace preferences and observer
 * subscription management to UI views.
 *
 * <p>
 * Requirements: REQ-20.
 * </p>
 */
public class WorkspaceService {

    private static final Logger LOG = LogManager.getLogger(WorkspaceService.class);

    private final AppSession appSession;
    private final WorkspaceNotifier notifier;
    private final LocalRepository localRepository;

    /**
     * Creates a workspace service backed by the shared session, workspace event
     * notifier, and local repository.
     *
     * @param appSession      shared session holding the active workspace
     * @param notifier        shared event broadcaster for workspace mutations
     * @param localRepository port for persisting global user preferences
     */
    public WorkspaceService(AppSession appSession, WorkspaceNotifier notifier, LocalRepository localRepository) {
        this.appSession = Objects.requireNonNull(appSession, "App session must not be null");
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
        this.localRepository = Objects.requireNonNull(localRepository, "Local repository must not be null");
    }

    /**
     * Registers a UI observer to receive pull-based notifications when workspace
     * state changes.
     *
     * @param observer observer instance to subscribe (must not be {@code null})
     */
    public void addObserver(WorkspaceObserver observer) {
        notifier.addObserver(observer);
    }

    /**
     * Unregisters a previously subscribed workspace observer.
     *
     * @param observer observer instance to remove (must not be {@code null})
     */
    public void removeObserver(WorkspaceObserver observer) {
        notifier.removeObserver(observer);
    }

    /**
     * Returns an immutable projection of the active workspace's global user
     * preferences.
     *
     * @return immutable {@link PreferencesView}
     */
    public PreferencesView getPreferences() {
        synchronized (appSession) {
            UserPreferences preferences = appSession.requireWorkspace().getPreferences();
            return new PreferencesView(preferences.getLanguage(), preferences.getRolloverTime(),
                    preferences.isAutoBuryNewCards());
        }
    }

    /**
     * Updates and persists global user preferences, marks them dirty for remote
     * synchronization, and emits {@link WorkspaceEventType#PREFERENCES_CHANGED}
     * outside the session lock when at least one preference changes.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     *
     * @param language         selected application language (must not be
     *                         {@code null})
     * @param rolloverTime     logical-day rollover time (must not be {@code null};
     *                         truncated to minute precision)
     * @param autoBuryNewCards whether newly created flashcards are automatically
     *                         buried for the current logical day
     * @throws StorageException if persisting updated preferences fails
     */
    public void updatePreferences(AppLanguage language, LocalTime rolloverTime, boolean autoBuryNewCards)
            throws StorageException {
        Objects.requireNonNull(language, "Language must not be null");
        Objects.requireNonNull(rolloverTime, "Rollover time must not be null");
        UserPreferences updated = new UserPreferences(rolloverTime, language, autoBuryNewCards);

        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            if (updated.equals(workspace.getPreferences())) {
                return;
            }
            localRepository.savePreferences(updated);
            workspace.updatePreferences(updated);
            appSession.markPreferencesDirty();
        }
        LOG.info("Updated user preferences (language={}, rollover={}, autoBury={})", updated.getLanguage(),
                updated.getRolloverTime(), updated.isAutoBuryNewCards());
        notifier.notifyObservers(WorkspaceEventType.PREFERENCES_CHANGED);
    }
}
