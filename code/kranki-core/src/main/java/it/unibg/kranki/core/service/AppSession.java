package it.unibg.kranki.core.service;

import java.util.Objects;
import java.util.Optional;

import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.Workspace;

/**
 * Shared thread-safe holder for the currently authenticated user's session
 * state, active {@link Workspace}, active {@link StudyStats}, and in-session
 * preferences dirty flag.
 *
 * <p>
 * Instantiated once at application startup in the composition root and shared
 * across application services without introducing cross-service dependencies.
 * Operational methods are intentionally package-private to enforce information
 * hiding outside {@code it.unibg.kranki.core.service}.
 * </p>
 */
public final class AppSession {

    private String currentUserEmail;
    private Workspace activeWorkspace;
    private StudyStats activeStudyStats;
    private boolean preferencesDirty;

    /**
     * Creates an initially closed session with no authenticated user, workspace, or
     * study statistics.
     */
    public AppSession() {
        // Starts closed until opened by authentication or session restoration.
    }

    /**
     * Opens or replaces the active session atomically with an empty
     * {@link StudyStats} aggregate.
     *
     * @param userEmail authenticated user's email address (must not be {@code null}
     *                  or blank)
     * @param workspace loaded domain workspace (must not be {@code null})
     * @throws IllegalArgumentException if {@code userEmail} is {@code null} or
     *                                  blank
     * @throws NullPointerException     if {@code workspace} is {@code null}
     */
    synchronized void open(String userEmail, Workspace workspace) {
        open(userEmail, workspace, StudyStats.empty());
    }

    /**
     * Opens or replaces the active session atomically with the authenticated user's
     * email, loaded workspace, and loaded study statistics, resetting the
     * in-session preferences dirty flag.
     *
     * @param userEmail  authenticated user's email address (must not be
     *                   {@code null} or blank)
     * @param workspace  loaded domain workspace (must not be {@code null})
     * @param studyStats loaded study statistics aggregate (must not be
     *                   {@code null})
     * @throws IllegalArgumentException if {@code userEmail} is {@code null} or
     *                                  blank
     * @throws NullPointerException     if {@code workspace} or {@code studyStats}
     *                                  is {@code null}
     */
    synchronized void open(String userEmail, Workspace workspace, StudyStats studyStats) {
        if (userEmail == null || userEmail.isBlank()) {
            throw new IllegalArgumentException("User email must not be null or blank");
        }
        Objects.requireNonNull(workspace, "Workspace must not be null");
        Objects.requireNonNull(studyStats, "Study stats must not be null");
        this.currentUserEmail = userEmail.strip();
        this.activeWorkspace = workspace;
        this.activeStudyStats = studyStats;
        this.preferencesDirty = false;
    }

    /**
     * Closes the active session idempotently, clearing the authenticated email,
     * workspace reference, study statistics reference, and preferences dirty flag.
     */
    synchronized void close() {
        this.currentUserEmail = null;
        this.activeWorkspace = null;
        this.activeStudyStats = null;
        this.preferencesDirty = false;
    }

    /**
     * Returns whether a user session, workspace, and study statistics aggregate are
     * currently active.
     *
     * @return {@code true} if the session is open
     */
    synchronized boolean isAuthenticated() {
        return activeWorkspace != null && activeStudyStats != null && currentUserEmail != null;
    }

    /**
     * Returns the email address of the currently authenticated user, if any.
     *
     * @return an {@link Optional} containing the active user's email, or empty if
     *         closed
     */
    synchronized Optional<String> getCurrentUserEmail() {
        return Optional.ofNullable(currentUserEmail);
    }

    /**
     * Returns the currently active {@link Workspace} or throws if no session is
     * open.
     *
     * @return the active {@link Workspace}
     * @throws IllegalStateException if no workspace session is currently active
     */
    synchronized Workspace requireWorkspace() {
        if (activeWorkspace == null) {
            throw new IllegalStateException("No active workspace session");
        }
        return activeWorkspace;
    }

    /**
     * Returns the currently active {@link StudyStats} aggregate or throws if no
     * session is open.
     *
     * @return the active {@link StudyStats}
     * @throws IllegalStateException if no workspace session is currently active
     */
    synchronized StudyStats requireStudyStats() {
        if (activeStudyStats == null) {
            throw new IllegalStateException("No active workspace session");
        }
        return activeStudyStats;
    }

    /**
     * Checks by reference identity whether {@code candidate} is still the active
     * workspace in this session.
     *
     * @param candidate workspace instance previously obtained from this session
     * @return {@code true} if {@code candidate} is non-null and matches the active
     *         workspace
     */
    synchronized boolean isActiveWorkspace(Workspace candidate) {
        return candidate != null && activeWorkspace == candidate;
    }

    /**
     * Checks by reference identity whether both {@code candidateWorkspace} and
     * {@code candidateStudyStats} are still active in this session.
     *
     * @param candidateWorkspace  workspace instance previously obtained from this
     *                            session
     * @param candidateStudyStats study statistics instance previously obtained from
     *                            this session
     * @return {@code true} if both candidates are non-null and match the active
     *         session references
     */
    synchronized boolean isActiveSession(Workspace candidateWorkspace, StudyStats candidateStudyStats) {
        return candidateWorkspace != null && candidateStudyStats != null && activeWorkspace == candidateWorkspace
                && activeStudyStats == candidateStudyStats;
    }

    /**
     * Marks global user preferences as modified in the current session and pending
     * remote synchronization.
     *
     * @throws IllegalStateException if no workspace session is currently active
     */
    synchronized void markPreferencesDirty() {
        requireWorkspace();
        this.preferencesDirty = true;
    }

    /**
     * Clears the in-session dirty flag for global user preferences after remote
     * synchronization confirms alignment.
     */
    synchronized void clearPreferencesDirty() {
        this.preferencesDirty = false;
    }

    /**
     * Returns whether global user preferences were modified in the current session
     * and have not yet been synchronized remotely.
     *
     * @return {@code true} if the session is active and preferences are dirty
     */
    synchronized boolean hasUnsyncedPreferences() {
        return activeWorkspace != null && preferencesDirty;
    }
}
