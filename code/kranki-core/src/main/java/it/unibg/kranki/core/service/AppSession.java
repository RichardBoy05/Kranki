package it.unibg.kranki.core.service;

import java.util.Objects;
import java.util.Optional;

import it.unibg.kranki.core.model.Workspace;

/**
 * Shared thread-safe holder for the currently authenticated user's session
 * state and active {@link Workspace}.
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

    /**
     * Creates an initially closed session with no authenticated user or active
     * workspace.
     */
    public AppSession() {
        // Starts closed until opened by authentication or session restoration.
    }

    /**
     * Opens or replaces the active session atomically with the authenticated user's
     * email and loaded workspace.
     *
     * @param userEmail authenticated user's email address (must not be {@code null}
     *                  or blank)
     * @param workspace loaded domain workspace (must not be {@code null})
     * @throws IllegalArgumentException if {@code userEmail} is {@code null} or
     *                                  blank
     * @throws NullPointerException     if {@code workspace} is {@code null}
     */
    synchronized void open(String userEmail, Workspace workspace) {
        if (userEmail == null || userEmail.isBlank()) {
            throw new IllegalArgumentException("User email must not be null or blank");
        }
        Objects.requireNonNull(workspace, "Workspace must not be null");
        this.currentUserEmail = userEmail.strip();
        this.activeWorkspace = workspace;
    }

    /**
     * Closes the active session idempotently, clearing the authenticated email and
     * workspace reference.
     */
    synchronized void close() {
        this.currentUserEmail = null;
        this.activeWorkspace = null;
    }

    /**
     * Returns whether a user session and workspace are currently active.
     *
     * @return {@code true} if both user email and workspace are active
     */
    synchronized boolean isAuthenticated() {
        return activeWorkspace != null && currentUserEmail != null;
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
}
